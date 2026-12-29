package io.github.salongazek.alitaptap

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.text.format.DateFormat
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator

class App(val key: String, val name: String, val component: ComponentName, val user: UserHandle, val fixed: Boolean) { val pkg: String get() = component.packageName }
class Fav(val key: String, val name: String)
/** A widget on a page; a height of FULL takes the whole page, and sized means its height was chosen by hand. With a kind it is one of Alitaptap's own, and its number is below zero. */
class Placed(val id: Int, var h: Int, val kind: String? = null, var sized: Boolean = false) { companion object { const val FULL = -1 } }

/** Everything that is remembered between starts. */
class Store(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("alitaptap", Context.MODE_PRIVATE)
    private fun put(k: String, v: Any) = p.edit().apply { when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); else -> putString(k, v as String) } }.apply()

    var theme: Theme get() = Theme.of(p.getString("theme", null)); set(v) = put("theme", v.id)
    var style: Style get() = Style.of(p.getString("style", null)); set(v) = put("style", v.id)
    /** Percent of the full text size. */
    var textSize: Int get() = p.getInt("textSize", 100).coerceIn(MIN_TEXT, 100); set(v) = put("textSize", v)
    var clock24: Boolean get() = p.getBoolean("clock24", DateFormat.is24HourFormat(ctx)); set(v) = put("clock24", v)
    /** The big battery on Home while charging. */
    var charging: Boolean get() = p.getBoolean("charging", true); set(v) = put("charging", v)
    val lightsDecided get() = p.contains("lights")
    var lights: Boolean get() = p.getBoolean("lights", false); set(v) = put("lights", v)
    /** Locked: no new page waits after the last one. */
    var locked: Boolean get() = p.getBoolean("locked", false); set(v) = put("locked", v)
    /** A widget waiting for Android's permission or setup screen. */
    var pending: String? get() = p.getString("pending", null); set(v) { if (v == null) p.edit().remove("pending").apply() else put("pending", v) }

    val favsDecided get() = p.contains("favs")
    var favs: List<Fav>
        get() = JSONArray(p.getString("favs", "[]")).let { a -> List(a.length()) { a.getJSONObject(it).run { Fav(getString("k"), getString("n")) } } }
        set(v) = put("favs", JSONArray(v.map { JSONObject().put("k", it.key).put("n", it.name) }).toString())
    var hidden: Set<String>
        get() = JSONArray(p.getString("hidden", "[]")).let { a -> List(a.length()) { a.getString(it) }.toSet() }
        set(v) = put("hidden", JSONArray(v.toList()).toString())
    var pages: List<List<Placed>>
        get() = JSONArray(p.getString("pages", "[[]]")).let { a -> List(a.length()) { i -> a.getJSONArray(i).let { r -> List(r.length()) { j -> r.getJSONObject(j).run { Placed(getInt("id"), getInt("h"), optString("k").ifEmpty { null }, optBoolean("s")) } } } } }
        set(v) = put("pages", JSONArray(v.map { r -> JSONArray(r.map { JSONObject().put("id", it.id).put("h", it.h).putOpt("k", it.kind).apply { if (it.sized) put("s", true) } }) }).toString())

    // What Alitaptap's own widgets hold, also kept out of the backup.
    private val o = ctx.getSharedPreferences("local", Context.MODE_PRIVATE)
    fun local(key: String) = JSONObject(o.getString(key, "{}")!!)
    fun setLocal(key: String, v: JSONObject?) = o.edit().apply { if (v == null) remove(key) else putString(key, v.toString()) }.apply()

    // Notes have their own file, so Android's backup can leave them out (res/xml/backup.xml and transfer.xml).
    private val q = ctx.getSharedPreferences("notes", Context.MODE_PRIVATE)
    /** The notes on a page. A page with none can still become a widget page. */
    fun notes(page: Int): List<Note> = JSONArray(q.getString("$page", "[]")).let { a -> List(a.length()) { a.getJSONObject(it).run { Note(getString("t"), optJSONArray("x")?.let { x -> List(x.length()) { i -> x.getInt(i) }.toSet() }) } } }
    fun setNotes(page: Int, v: List<Note>) = q.edit().apply { if (v.isEmpty()) remove("$page") else putString("$page", JSONArray(v.map { n -> JSONObject().put("t", n.text).apply { n.ticks?.let { put("x", JSONArray(it.sorted())) } } }).toString()) }.apply()

    companion object { const val MAX_FAVS = 8; const val MAX_PAGES = 12; const val MIN_TEXT = 60; const val TEXT_STEP = 5 }
}

enum class Style(val id: String, val title: String) {
    READOUT("a", "Readout"), STACK("b", "Stack"), FIREFLIES("c", "Fireflies");
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: READOUT }
}

object Apps {
    fun load(ctx: Context): List<App> {
        val la = ctx.getSystemService(LauncherApps::class.java); val um = ctx.getSystemService(UserManager::class.java)
        val order = Collator.getInstance()
        return la.profiles.flatMap { u ->
            val serial = um.getSerialNumberForUser(u)
            la.getActivityList(null, u).map { App(it.componentName.flattenToShortString() + "#" + serial, it.label.toString().trim(), it.componentName, u, it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 && it.applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0) }
        }.sortedWith { a, b -> order.compare(a.name, b.name) }
    }
    fun mine(a: App, ctx: Context) = a.pkg == ctx.packageName && a.user == Process.myUserHandle()
}
