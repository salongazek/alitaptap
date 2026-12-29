package io.github.salongazek.alitaptap

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager

/** One waiting notification. Only which app it belongs to is kept, never what it says. */
class Light(val key: String, val pkg: String, val user: UserHandle, val call: Boolean, val time: Long)

class Lights : NotificationListenerService() {
    override fun onListenerConnected() { live = this; read() }
    override fun onListenerDisconnected() { live = null; publish(emptyList()) }
    override fun onNotificationPosted(n: StatusBarNotification?) = read()
    override fun onNotificationRemoved(n: StatusBarNotification?) = read()

    private fun read() {
        if (!Store(this).lights) return publish(emptyList())
        val all = try { activeNotifications?.toList().orEmpty() } catch (e: RuntimeException) { return }
        val rank = Ranking(); val dialer = getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        fun summary(s: StatusBarNotification) = s.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val grouped = all.filter { !summary(it) }.map { it.groupKey }.toSet()
        publish(all.filter { s ->
            s.isClearable && s.packageName != packageName && !(summary(s) && s.groupKey in grouped) &&
                !(currentRanking.getRanking(s.key, rank) && rank.importance <= android.app.NotificationManager.IMPORTANCE_MIN)
        }.map { Light(it.key, it.packageName, it.user, it.packageName == dialer || it.notification.category == Notification.CATEGORY_CALL, it.postTime) }.sortedBy { it.time })
    }

    companion object {
        private var live: Lights? = null
        private val main = Handler(Looper.getMainLooper())
        /** Oldest first. Read and written on the main thread. */
        var now: List<Light> = emptyList(); private set
        var changed: (() -> Unit)? = null
        private fun publish(l: List<Light>) { main.post { if (l.map { it.key } != now.map { it.key }) { now = l; changed?.invoke() } } }
        fun reread() { live?.read() ?: publish(emptyList()) }
        fun component(c: Context) = ComponentName(c, Lights::class.java)
        fun allowed(c: Context) = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty()
            .split(":").any { ComponentName.unflattenFromString(it) == component(c) }
    }
}
