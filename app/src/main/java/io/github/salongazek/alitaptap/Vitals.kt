package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.view.View
import kotlin.math.roundToInt

/** Battery, Wi-Fi and signal, read only while the launcher is on screen. None of it needs a permission Android asks about. */
@Suppress("DEPRECATION")
class Vitals(private val ctx: Context, private val changed: () -> Unit) {
    /** Percent, or -1 until it's known. */
    var level = -1; private set
    var plugged = false; private set
    /** 0 to 3, or null when not connected. */
    var wifi: Int? = null; private set
    /** 0 to 4, or null without a SIM. */
    var cell: Int? = null; private set
    private val main = Handler(Looper.getMainLooper()); private var on = false
    private val net get() = ctx.getSystemService(ConnectivityManager::class.java)
    private var phone: TelephonyManager? = null; private var ears: PhoneStateListener? = null; private var links: ConnectivityManager.NetworkCallback? = null

    private val battery = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = read(i) }
    private fun read(i: Intent) {
        val l = Meter.percent(i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); val p = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (l != level || p != plugged) { level = l; plugged = p; changed() }
    }
    fun start() {
        if (on) return; on = true
        ctx.registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::read)
        wifi = null
        val l = object : ConnectivityManager.NetworkCallback() {
            private fun say(v: Int?) { main.post { if (on && links === this && wifi != v) { wifi = v; changed() } } }
            override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = say(if (Build.VERSION.SDK_INT >= 29 && c.signalStrength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) Meter.wifi(c.signalStrength) else 3)
            override fun onLost(n: Network) = say(null)
        }
        links = l; try { net.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), l) } catch (_: RuntimeException) { links = null }
        listen()
        changed()
    }
    /** The SIM that carries data, when there are two. */
    private fun listen() {
        cell = null
        try {
            val all = ctx.getSystemService(TelephonyManager::class.java) ?: return; val sub = SubscriptionManager.getDefaultDataSubscriptionId()
            val tm = if (sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) all.createForSubscriptionId(sub) else all
            if (tm.simState == TelephonyManager.SIM_STATE_ABSENT) return
            val e = object : PhoneStateListener() { override fun onSignalStrengthsChanged(s: SignalStrength?) { if (!on || ears !== this) return; val v = (s?.level ?: 0).coerceIn(0, 4); if (cell != v) { cell = v; changed() } } }
            ears = e; phone = tm; cell = 0; tm.listen(e, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
        } catch (_: RuntimeException) { cell = null }
    }
    fun stop() {
        if (!on) return; on = false
        ctx.unregisterReceiver(battery); links?.let { try { net.unregisterNetworkCallback(it) } catch (_: RuntimeException) {} }; links = null
        try { ears?.let { phone?.listen(it, PhoneStateListener.LISTEN_NONE) } } catch (_: RuntimeException) {}; ears = null
    }
}

/** The top line, in place of Android's: signal, Wi-Fi and battery in dots. The time joins them where the big clock isn't in sight. */
@SuppressLint("ViewConstructor")
class Strip(var kit: Kit, private val v: Vitals) : View(kit.ctx) {
    var time = ""; set(s) { if (field != s) { field = s; invalidate() } }
    /** Home is in front, so the time is already shown big. */
    var atHome = true; set(b) { if (field != b) { field = b; invalidate() } }
    /** The big battery is showing its own percentage. */
    var bigBattery = false; set(b) { if (field != b) { field = b; invalidate() } }
    /** Room taken by a camera hole in a corner. */
    var holeLeft = 0; var holeRight = 0
    private val p = Paint(); private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.medium(context) }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    fun refresh() {
        contentDescription = listOfNotNull("Battery ${v.level}%" + if (v.plugged) ", charging" else "", v.wifi?.let { "Wi-Fi $it of 3" }, v.cell?.let { "Signal $it of 4" }).joinToString(", "); invalidate()
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(kit.th.bg)
        // The icons are as tall as the numbers beside them, at any text size.
        val size = kit.type(14f); t.textSize = size; val tall = android.graphics.Rect().also { t.getTextBounds("0", 0, 1, it) }.height()
        val rows = 5; val step = (tall / rows.toFloat()).roundToInt().coerceAtLeast(2); val d = step - maxOf(1, step / 4)
        val y0 = (height - rows * step) / 2; val base = y0 + (rows * step - (step - d) + tall) / 2f
        val on = kit.th.main; val off = Theme.alpha(kit.th.muted, .35f)
        fun dot(x: Int, i: Int, j: Int, color: Int) { p.color = color; c.drawRect((x + i * step).toFloat(), (y0 + j * step).toFloat(), (x + i * step + d).toFloat(), (y0 + j * step + d).toFloat(), p) }
        if (!atHome) { t.color = on; c.drawText(time, holeLeft + kit.px(29).toFloat(), base, t) }
        var x = width - holeRight - kit.px(29)
        val gap = (size * .7f).toInt()
        if (v.level >= 0) {
            val tone = if (v.plugged || v.level > 20) on else if (v.level > 10) kit.th.amber else kit.th.red
            if (!(atHome && bigBattery)) { t.color = tone; val s = "${v.level}%"; x -= t.measureText(s).toInt(); c.drawText(s, x.toFloat(), base, t); x -= (size * .4f).toInt() }
            x -= Meter.BATTERY * step - (step - d)
            for (j in 0 until rows) for (i in 0 until Meter.BATTERY) when (Meter.battery(i, j, v.level)) { 2 -> dot(x, i, j, tone); 1 -> dot(x, i, j, off) }
            if (v.plugged) { x -= (size * .3f).toInt() + 3 * step; Meter.BOLT.forEachIndexed { j, r -> r.forEachIndexed { i, ch -> if (ch == '#') dot(x, i, j, tone) } } }
            x -= gap
        }
        v.wifi?.let { n -> x -= 7 * step; Meter.WIFI.forEachIndexed { j, r -> r.forEachIndexed { i, ch -> if (ch != '.') dot(x, i, j, if (ch - '0' <= n) on else off) } }; x -= gap }
        v.cell?.let { n -> x -= 7 * step; for (b in 0 until 4) for (j in 0..b) dot(x, b * 2, rows - 1 - j, if (b < n) on else off) }
    }
}
