package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.roundToInt

@SuppressLint("RtlHardcoded", "SetTextI18n")
@Suppress("DEPRECATION")
class MainActivity : Activity() {
    internal lateinit var store: Store
    internal lateinit var kit: Kit
    private val own = Locals(this)
    private lateinit var root: FrameLayout
    private lateinit var pager: Pager
    private lateinit var dots: LinearLayout
    private lateinit var host: AppWidgetHost
    private val widgets by lazy { AppWidgetManager.getInstance(this) }
    private val la by lazy { getSystemService(LauncherApps::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val sky = Sky()
    private var home: HomeView? = null
    private var apps: List<App> = emptyList()
    private val vitals by lazy { Vitals(applicationContext, ::vital) }
    private lateinit var strip: Strip
    private var shown = false; private var charging = false
    internal var top = 0; internal var bottom = 0; private var nav = 0

    /** Whatever is open above the pages, last one on top. */
    internal class Over(val kind: String, val view: View, val closed: () -> Unit = {})
    private val overs = ArrayList<Over>()

    private val clock = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { tick() } }
    private val packages = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) {
            val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(u ?: return)
            store.favs = store.favs.filter { !(it.key.startsWith("$p/") && it.key.endsWith("#$serial")) }; loadApps()
        }
        override fun onPackageAdded(p: String?, u: UserHandle?) = loadApps()
        override fun onPackageChanged(p: String?, u: UserHandle?) = loadApps()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = loadApps()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = loadApps()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this); host = object : AppWidgetHost(applicationContext, 1) {
            // Said before the widget is first drawn, or it stays dark on a light page until its next update.
            override fun onCreateView(c: Context, id: Int, info: AppWidgetProviderInfo?) = object : AppWidgetHostView(c) {
                // Android puts its own margin back each time the app behind the widget updates.
                override fun setAppWidget(id: Int, info: AppWidgetProviderInfo?) { super.setAppWidget(id, info); setPadding(0, 0, 0, 0) }
            }.apply { if (Build.VERSION.SDK_INT >= 29) setOnLightBackground(store.theme.light) }
        }
        build(); loadApps()
        la.registerCallback(packages, main)
        Lights.changed = { drawHome(); overs.firstOrNull { it.kind == "settings" }?.let { showSettings() } }
        dropLostWidgets()
    }
    override fun onStart() {
        super.onStart()
        registerReceiver(clock, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED) })
        call(); if (Build.VERSION.SDK_INT >= 31) sound.addOnModeChangedListener(mainExecutor, calls as AudioManager.OnModeChangedListener)
        shown = true; tick(); vitals.start(); home?.wake(); try { host.startListening() } catch (_: RuntimeException) {}
    }
    override fun onResume() { super.onResume(); if (overs.any { it.kind == "settings" }) { Lights.reread(); showSettings() } }
    override fun onStop() {
        super.onStop(); if (Build.VERSION.SDK_INT >= 31) sound.removeOnModeChangedListener(calls as AudioManager.OnModeChangedListener)
        shown = false; vitals.stop(); unregisterReceiver(clock); try { host.stopListening() } catch (_: RuntimeException) {}
        while (overs.lastOrNull()?.kind in listOf("drawer", "menu")) close(false)
        overs.forEach { (it.view as? NoteEditor)?.saveNow() }
    }
    override fun onDestroy() { super.onDestroy(); la.unregisterCallback(packages); Lights.changed = null }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (i?.hasCategory(Intent.CATEGORY_HOME) == true) { stopResize(); while (overs.isNotEmpty()) close(false); pager.go(0) } }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (stopResize()) return; if (overs.isNotEmpty()) close() else pager.go(0) }

    // ---- the top line and charging

    private var day = java.time.LocalDate.now()
    private fun tick() { java.time.LocalDate.now().let { if (it != day) { day = it; refill() } }; call(); home?.tick(); home?.let { strip.time = it.time } }
    private fun vital() {
        strip.refresh(); val now = big() != null
        if (now != charging) { drawHome(); home?.fadeClock() } else if (now) home?.charge(vitals.level)
    }
    /** The percentage for the big battery, or null when the big clock shows. */
    private fun big() = if (store.charging && vitals.plugged && vitals.level >= 0) vitals.level else null
    internal fun isOpen(kind: String) = overs.any { it.kind == kind }
    private fun homeInFront() = pager.page == 0 && overs.none { it.kind != "menu" }
    private fun front() { strip.atHome = homeInFront(); if (strip.atHome) home?.wake() }
    // During a call Android keeps its own bar up and still tells the launcher it's hidden, so the two lines would overlap.
    // The call itself can be seen, so Android's bar gets the top until it's over.
    private val sound by lazy { getSystemService(AudioManager::class.java) }
    private var calling = false
    private val calls: Any? by lazy { if (Build.VERSION.SDK_INT >= 31) AudioManager.OnModeChangedListener { call() } else null }
    private fun call() { val now = sound.mode == AudioManager.MODE_IN_CALL || sound.mode == AudioManager.MODE_IN_COMMUNICATION; if (now != calling) { calling = now; bars() } }
    private fun bars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            (if (calling) 0 else View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) or
            (if (kit.th.light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        strip.visibility = if (calling) View.INVISIBLE else View.VISIBLE
    }
    // Pulling down from the top edge brings Android's own bar in over ours, so ours steps aside until it's gone.
    private val back = Runnable { strip.animate().alpha(1f).setDuration(150).start() }
    private var edge = -1f
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) edge = if (e.y < maxOf(top, kit.px(30))) e.y else -1f
        else if (edge >= 0 && (e.y - edge > kit.px(8) || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL)) { edge = -1f; strip.animate().cancel(); strip.alpha = 0f; main.removeCallbacks(back); main.postDelayed(back, 4200) }
        return super.dispatchTouchEvent(e)
    }

    // ---- building the screen

    private fun build() {
        val th = store.theme; val w = resources.displayMetrics.widthPixels
        kit = Kit(this, th, w / 432f, store.textSize / 100f); overs.clear(); home = null
        window.setBackgroundDrawable(ColorDrawable(th.bg))
        if (Build.VERSION.SDK_INT >= 29) { window.isNavigationBarContrastEnforced = false; window.isStatusBarContrastEnforced = false }
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        root = FrameLayout(this); pager = Pager(this, { showDrawer() }, { if (it == 0) { root.performHapticFeedback(0); showSettings() } }, { markPage() }); dots = LinearLayout(this)
        root.addView(pager, kit.at(-1, -1)); root.addView(dots)
        strip = Strip(kit, vitals).apply { translationZ = 40 * kit.u; outlineProvider = null }; root.addView(strip, kit.at(-1, maxOf(top, kit.px(30)))); strip.refresh(); bars()
        root.setOnApplyWindowInsetsListener { _, i ->
            val hole = if (Build.VERSION.SDK_INT >= 28) i.displayCutout else null
            // The bar is hidden, but its height is still where the camera hole sits.
            val t = if (Build.VERSION.SDK_INT >= 30) i.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars()).top else i.stableInsetTop
            if (hole != null && Build.VERSION.SDK_INT >= 28) { val w = resources.displayMetrics.widthPixels; for (r in hole.boundingRects) if (r.top <= 0 && !r.isEmpty) { if (r.right < w * .4f) strip.holeLeft = r.right else if (r.left > w * .6f) strip.holeRight = w - r.left } }
            insets(maxOf(t, if (hole != null && Build.VERSION.SDK_INT >= 28) hole.safeInsetTop else 0), i.systemWindowInsetBottom, i.stableInsetBottom); i
        }
        setContentView(root); root.requestApplyInsets()
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) root.post { fillPages() } }
        fillPages()
    }
    private fun insets(t: Int, b: Int, n: Int) {
        val moved = t != top || n != nav; top = t; bottom = b; nav = n
        if (moved) { strip.layoutParams = kit.at(-1, maxOf(top, kit.px(30))); fillPages(); if (overs.any { it.kind == "settings" }) showSettings() }
        overs.forEach { (it.view as? Drawer)?.inset(b, b > n); (it.view as? NoteEditor)?.inset(b); (it.view as? Form)?.inset(b) }
    }
    /** Extra room for a navigation bar with buttons; the gesture line already fits. */
    private fun extra() = (nav - kit.px(30)).coerceAtLeast(0)

    private fun fillPages() {
        if (root.width == 0) return
        val at = pager.page; val y = (1 until pager.childCount).map { scroller(it)?.scrollY ?: 0 }
        fit(); pager.removeAllViews(); pager.addView(FrameLayout(this)); drawHome()
        store.pages.forEachIndexed { i, _ -> pager.addView(page(i)); scroller(i + 1)?.start = y.getOrElse(i) { 0 } }
        dots.layoutParams = kit.at(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, b = kit.px(34) + extra())
        pager.go(at, false)
    }
    private fun scroller(at: Int) = pager.getChildAt(at).let { it as? PageScroll ?: (it as? NotesPage)?.scroll }
    /** Only this page again, so widgets elsewhere stay as they are. */
    private fun redraw(n: Int, y: Int = scroller(n + 1)?.scrollY ?: 0) { pager.removeViewAt(n + 1); pager.addView(page(n), n + 1); scroller(n + 1)?.start = y
        fit(); val want = store.pages.size + 1
        while (pager.childCount > want) pager.removeViewAt(pager.childCount - 1)
        while (pager.childCount < want) pager.addView(page(pager.childCount - 1))
        pager.go(pager.page, false)
    }
    /** Every page up to the last one in use, and then one empty page that asks what it should be, unless pages are locked. */
    private fun fit() {
        val old = store.pages; val used = old.indices.indexOfLast { old[it].isNotEmpty() || store.notes(it).isNotEmpty() } + 1
        val want = if (store.locked) used else maxOf(used, minOf(used + 1, Store.MAX_PAGES))
        if (want != old.size) store.pages = List(want) { old.getOrElse(it) { emptyList() } }
    }
    private fun markPage() {
        front()
        dots.removeAllViews()
        for (i in 0 until pager.childCount) dots.addView(View(this).apply { setBackgroundColor(if (i == pager.page) kit.th.main else Theme.alpha(kit.th.muted, .4f)) }, LinearLayout.LayoutParams(kit.px(6), kit.px(6)).apply { if (i > 0) leftMargin = kit.px(8) })
    }
    private fun lightKey(l: Light): String? { val f = store.favs.map { it.key }.toSet(); val mine = apps.filter { it.pkg == l.pkg && it.user == l.user }; return (mine.firstOrNull { it.key in f } ?: mine.firstOrNull())?.key }
    private fun makeHome(style: Style, lights: List<Light>, live: Boolean, key: (Light) -> String? = ::lightKey) = HomeView(this, kit.th, style, root.width, root.height, extra(), store.favs, lights, store.clock24, if (live) sky else Sky(), key, kit.scale,
        if (live) { f -> apps.firstOrNull { it.key == f.key }?.let { open(it) } } else null, if (live) { f, v -> apps.firstOrNull { it.key == f.key }?.let { menuFor(it, v, home!!.rows) } } else null,
        if (live) big() else null) { live && shown && homeInFront() }
    private fun drawHome() {
        val box = pager.getChildAt(0) as? FrameLayout ?: return
        box.removeAllViews(); home = makeHome(store.style, if (store.lights) Lights.now else emptyList(), true).also { box.addView(it, kit.at(-1, -1)); strip.time = it.time }
        charging = big() != null; strip.bigBattery = charging
    }

    // ---- apps

    private fun loadApps() { thread {
        val l = try { Apps.load(this) } catch (e: RuntimeException) { return@thread }
        main.post {
            if (isDestroyed) return@post
            apps = l; if (!store.favsDecided && l.isNotEmpty()) store.favs = firstFavs(l)
            // Keep names current. An app that's missing keeps its place: it may only be updating.
            val names = l.associate { it.key to it.name }; val now = store.favs; val next = now.map { Fav(it.key, names[it.key] ?: it.name) }
            if (next.zip(now).any { (a, b) -> a.name != b.name }) store.favs = next
            drawHome()
        }
    } }
    private fun firstFavs(l: List<App>): List<Fav> {
        fun by(i: Intent) = packageManager.resolveActivity(i, 0)?.activityInfo?.packageName
        val want = listOf(getSystemService(TelecomManager::class.java)?.defaultDialerPackage, Telephony.Sms.getDefaultSmsPackage(this), by(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)), by(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
            by(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))), by(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)), by(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)))
        return want.filterNotNull().mapNotNull { p -> l.firstOrNull { it.pkg == p } }.distinctBy { it.key }.map { Fav(it.key, it.name) }
    }
    private fun open(a: App) {
        if (Apps.mine(a, this)) { while (overs.isNotEmpty()) close(false); showSettings(); return }
        try { la.startMainActivity(a.component, a.user, null, null) } catch (_: RuntimeException) { loadApps() }
    }
    private fun setFav(a: App, on: Boolean) { val f = store.favs.filter { it.key != a.key }; store.favs = if (on && f.size < Store.MAX_FAVS) f + Fav(a.key, a.name) else f; drawHome() }
    private fun setHidden(a: App, on: Boolean) { store.hidden = if (on) store.hidden + a.key else store.hidden - a.key; if (on) setFav(a, false) }
    private fun menuFor(a: App, v: View, others: List<View>) {
        (overs.lastOrNull()?.view as? Drawer)?.hideKeyboard()
        val fav = store.favs.any { it.key == a.key }; val items = ArrayList<Item>()
        if (fav) items += Item("Remove from favorites") { setFav(a, false) } else if (store.favs.size < Store.MAX_FAVS) items += Item("Add to favorites") { setFav(a, true) }
        if (!Apps.mine(a, this)) items += Item("Hide") { setHidden(a, true); if (overs.lastOrNull()?.kind == "drawer") { close(false); showDrawer() } }
        items += Item("App info") { try { la.startAppDetailsActivity(a.component, a.user, null, null) } catch (_: RuntimeException) {} }
        if (!a.fixed) items += Item("Uninstall", kit.th.red) { startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null)).putExtra(Intent.EXTRA_USER, a.user)) }
        menu(v, others, items)
    }

    // ---- things that open above the pages

    internal fun push(o: Over, rise: Float = 0f) {
        overs += o; root.addView(o.view, kit.at(-1, -1)); front()
        if (rise > 0) { o.view.alpha = 0f; o.view.translationY = rise * kit.u; o.view.animate().alpha(1f).translationY(0f).setDuration(150).start() }
    }
    internal fun close(animate: Boolean = true) {
        val o = overs.removeLastOrNull() ?: return; o.closed(); (o.view as? Drawer)?.hideKeyboard(); (o.view as? NoteEditor)?.hideKeyboard(); (o.view as? Form)?.hideKeyboard()
        if (animate && o.kind == "drawer") o.view.animate().alpha(0f).translationY(60 * kit.u).setDuration(130).withEndAction { root.removeView(o.view) }.start() else root.removeView(o.view)
        front()
    }

    internal class Item(val name: String, val color: Int? = null, val run: () -> Unit)
    internal fun menu(by: View, others: List<View>, items: List<Item>) {
        val cover = FrameLayout(this).apply { isClickable = true; setOnClickListener { close() } }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, kit.px(8), 0, kit.px(8)); elevation = 14 * kit.u; outlineProvider = ViewOutlineProvider.BACKGROUND; isClickable = true
            background = GradientDrawable().apply { setColor(kit.th.panel); cornerRadius = 3 * kit.u; setStroke(kit.px(1), kit.th.rule) }
            for (i in items) addView(kit.text(i.name, 17f, i.color ?: kit.th.main, 46f).apply { setPadding(kit.px(18), 0, kit.px(18), 0); setOnClickListener { close(); i.run() } }, LinearLayout.LayoutParams(-1, kit.px(46)))
        }
        val at = IntArray(2); by.getLocationInWindow(at); val h = kit.px(16 + 46 * items.size); val gap = kit.px(6)
        val y = if (at[1] - gap - h > top) at[1] - gap - h else (at[1] + by.height + gap).coerceAtMost(root.height - h - nav - gap)
        val x = (at[0] + by.paddingLeft).coerceIn(kit.px(18), root.width - kit.px(288))
        cover.addView(box, kit.at(kit.px(270), -2, l = x, t = y))
        others.forEach { if (it !== by) it.alpha = .22f }
        push(Over("menu", cover) { others.forEach { it.alpha = 1f } })
    }

    private fun showDrawer() {
        if (overs.any { it.kind == "drawer" }) return; val hidden = store.hidden
        val d = Drawer(kit, apps.filter { it.key !in hidden }, top, ::open, ::menuFor) { close() }
        d.inset(bottom, bottom > nav); push(Over("drawer", d), 80f)
    }

    /** A full page with a title; it can be redrawn in place, keeping its scroll. */
    internal fun sheet(kind: String, title: String, right: String = "", fill: (LinearLayout) -> Unit) {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.px(24), maxOf(kit.px(62), top + kit.px(14)), kit.px(24), nav + kit.px(24)); clipToPadding = false }
        val head = LinearLayout(this); head.addView(kit.text(title, 17f, line = 24f).apply { letterSpacing = .06f }, LinearLayout.LayoutParams(0, -2, 1f)); head.addView(kit.text(right, 16f, kit.th.muted, 24f)); body.addView(head); rule(body, 12, 6)
        fill(body)
        val old = overs.firstOrNull { it.kind == kind }
        if (old != null) { val s = old.view as ScrollView; val y = s.scrollY; s.removeAllViews(); s.addView(body); s.post { s.scrollY = y } }
        else push(Over(kind, ScrollView(this).apply { setBackgroundColor(kit.th.bg); isClickable = true; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; isFillViewport = true; addView(body) }))
    }
    internal fun rule(to: LinearLayout, above: Int, below: Int) = to.addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.px(2)).apply { topMargin = kit.px(above); bottomMargin = kit.px(below) })
    internal fun row(to: LinearLayout, left: String, right: String, color: Int = kit.th.main, tap: (View) -> Unit): LinearLayout {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; clipToPadding = false }; val h = 54 * kit.gap
        r.addView(kit.text(left, 19f, color, h), LinearLayout.LayoutParams(0, kit.px(h), 1f)); r.addView(kit.text(right, 17f, kit.th.muted, h)); r.setOnClickListener { tap(r) }
        to.addView(r, LinearLayout.LayoutParams(-1, kit.px(h))); return r
    }

    private fun lightsOn() = store.lights && Lights.allowed(this)
    private fun turnLights(on: Boolean) {
        store.lights = on; Lights.reread(); drawHome()
        if (on && !Lights.allowed(this)) {
            val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            val mine = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Lights.component(this).flattenToString()) else list
            try { startActivity(mine) } catch (_: RuntimeException) { try { startActivity(list) } catch (_: RuntimeException) {} }
        }
    }
    private fun isHome() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName

    private fun showSettings(): Unit = sheet("settings", "SETTINGS") { b ->
        b.addView(kit.text("home", 15f, kit.th.muted, 21f), LinearLayout.LayoutParams(-2, -2).apply { topMargin = kit.px(12); bottomMargin = kit.px(14) })
        val line = LinearLayout(this)
        Style.entries.forEachIndexed { i, s ->
            val on = store.style == s; if (i > 0) line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            line.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val edge = kit.px(if (on) 2 else 1)
                addView(ImageView(context).apply {
                    setImageBitmap(small(s)); setPadding(edge, edge, edge, edge); scaleType = ImageView.ScaleType.FIT_XY; alpha = if (on) 1f else .6f; clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 8 * kit.u; setColor(kit.th.bg) }
                    foreground = GradientDrawable().apply { cornerRadius = 8 * kit.u; setStroke(edge, if (on) kit.th.main else Theme.alpha(kit.th.muted, .6f)) }
                }, LinearLayout.LayoutParams(kit.px(118), kit.px(269)))
                addView(kit.text(s.title, 15f, if (on) kit.th.main else kit.th.muted, 21f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(10) })
                contentDescription = s.title; isSelected = on
                setOnClickListener { store.style = s; drawHome(); if (s == Style.FIREFLIES && !store.lightsDecided) turnLights(true); showSettings() }
            })
        }
        b.addView(line); rule(b, 26, 8)
        if (!isHome()) row(b, "Set as home app", "") { try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (_: RuntimeException) {} }
        row(b, "Theme", kit.th.name) { store.theme = Theme.after(kit.th); build(); root.post { showSettings() } }
        textRow(b)
        row(b, "Clock", if (store.clock24) "24h" else "12h") { store.clock24 = !store.clock24; drawHome(); showSettings() }
        row(b, "Charging battery", if (store.charging) "on" else "off") { store.charging = !store.charging; drawHome(); showSettings() }
        row(b, "Notification lights", if (lightsOn()) "on" else "off") { turnLights(!lightsOn()); showSettings() }
        row(b, "Favorites", "${store.favs.size}") { showFavs() }
        row(b, "Hidden apps", "${store.hidden.count { k -> apps.any { it.key == k } }}") { showHidden() }
        row(b, "Lock pages", if (store.locked) "on" else "off") { store.locked = !store.locked; fillPages(); showSettings() }
    }
    private fun textRow(to: LinearLayout) {
        val h = kit.px(54 * kit.gap); val value = kit.text("${store.textSize}%", 17f, kit.th.muted).apply { gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL }
        val bar = SeekBar(this).apply {
            max = (100 - Store.MIN_TEXT) / Store.TEXT_STEP; progress = (store.textSize - Store.MIN_TEXT) / Store.TEXT_STEP
            background = null; splitTrack = false; contentDescription = "Text size"; setPadding(kit.px(8), 0, kit.px(8), 0); thumbOffset = kit.px(6)
            progressDrawable = Track(kit); thumb = GradientDrawable().apply { setColor(kit.th.main); setSize(kit.px(12), kit.px(22)) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                var held = false
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                    if (!user) return
                    store.textSize = Store.MIN_TEXT + p * Store.TEXT_STEP; value.text = "${store.textSize}%"
                    // While the finger is down only the letters change, so the slider stays under it.
                    retype(to, Kit(context, kit.th, kit.u, store.textSize / 100f)); if (!held) s.post { sized() }
                }
                override fun onStartTrackingTouch(s: SeekBar) { held = true }
                override fun onStopTrackingTouch(s: SeekBar) { held = false; s.post { sized() } }
            })
        }
        to.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; clipToPadding = false; clipChildren = false
            addView(kit.text("Text size", 19f), LinearLayout.LayoutParams(kit.px(122), h)); addView(bar, LinearLayout.LayoutParams(0, h, 1f)); addView(value, LinearLayout.LayoutParams(kit.px(52), h))
        }, LinearLayout.LayoutParams(-1, h))
    }
    private fun retype(v: View, k: Kit) { if (v is TextView) (v.tag as? Float)?.let { v.setTextSize(0, k.type(it)) } else if (v is ViewGroup) for (i in 0 until v.childCount) retype(v.getChildAt(i), k) }
    private fun sized() { kit = Kit(this, kit.th, kit.u, store.textSize / 100f); strip.kit = kit; strip.invalidate(); fillPages(); showSettings() }
    /** A home style drawn small, with the real favorites. */
    private fun small(s: Style): Bitmap {
        val now = System.currentTimeMillis(); val me = android.os.Process.myUserHandle()
        val real = store.lights && Lights.now.isNotEmpty(); val f = store.favs.map { it.key }
        val lights = if (real) Lights.now else listOf("ab" to 1, "f" to 0, "i" to 1, "o" to 2, "q" to 1).mapIndexed { i, (k, who) -> Light(k, f.getOrElse(who) { "" }, me, i == 1, now + i) }
        val v = if (real) makeHome(s, lights, false) else makeHome(s, lights, false) { it.pkg }; val w = root.width; val h = root.height; val k = kit.px(118) * 2f / w
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap((w * k).roundToInt(), (h * k).roundToInt(), Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(kit.th.bg); scale(k, k); v.draw(this) }
        return Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
    }
    private fun showFavs(): Unit = sheet("list", "FAVORITES", "${store.favs.size}/${Store.MAX_FAVS}") { b ->
        val f = store.favs
        f.forEachIndexed { i, x ->
            val r = row(b, x.name, "") { store.favs = store.favs.filter { it.key != x.key }; drawHome(); showFavs(); showSettings() }
            if (i > 0) r.addView(kit.text("up", 17f, kit.th.muted, 54f).apply { gravity = Gravity.CENTER; contentDescription = "Move ${x.name} up"; setOnClickListener { store.favs = f.toMutableList().apply { add(i - 1, removeAt(i)) }; drawHome(); showFavs() } }, LinearLayout.LayoutParams(kit.px(54), kit.px(54)))
        }
        if (f.isNotEmpty()) rule(b, 8, 8)
        for (a in apps) if (f.none { it.key == a.key } && a.key !in store.hidden) row(b, a.name, "", kit.th.muted) { setFav(a, true); showFavs(); showSettings() }
    }
    private fun showHidden(): Unit = sheet("list", "HIDDEN APPS") { b ->
        val h = store.hidden; val (yes, no) = apps.filter { !Apps.mine(it, this) }.partition { it.key in h }
        for (a in yes) row(b, a.name, "") { setHidden(a, false); showHidden(); showSettings() }
        if (yes.isNotEmpty()) rule(b, 8, 8)
        for (a in no) row(b, a.name, "", kit.th.muted) { setHidden(a, true); showHidden(); showSettings() }
    }

    // ---- widgets

    private var sizing: WidgetCell? = null
    private fun stopResize(): Boolean { val c = sizing ?: return false; sizing = null; c.resizing = false; if (c.item.h != Placed.FULL) c.item.sized = true; savePage(c); if (c.item.h != Placed.FULL) fillPages(); return true }
    /** Alitaptap's own widgets again, wherever they are, after something in them changed. */
    internal fun refill() { for (i in 1 until pager.childCount) ((pager.getChildAt(i) as? PageScroll)?.getChildAt(0) as? ViewGroup)?.let { b -> for (k in 0 until b.childCount) ((b.getChildAt(k) as? WidgetCell)?.content as? LocalView)?.fill() } }
    private fun savePage(c: WidgetCell) { store.pages = store.pages.map { p -> p.map { if (it.id == c.item.id) Placed(it.id, c.item.h, it.kind, c.item.sized) else it } } }

    private fun page(n: Int): View {
        val high = maxOf(kit.px(58), top + kit.px(10)); val mine = store.pages[n]; val notes = if (mine.isEmpty()) store.notes(n) else emptyList()
        if (notes.isNotEmpty()) return NotesPage(kit, notes, high, extra() + kit.px(50), { i, at -> showNote(n, i, at) }, { i, v, all -> noteMenu(n, i, v, all) }, { store.setNotes(n, it) }) { newNote(n, it) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.px(18), high, kit.px(18), extra() + kit.px(60)) }
        // An empty page can become either kind.
        if (mine.isEmpty()) {
            body.setPadding(kit.px(24), high, kit.px(24), 0)
            row(body, "Widgets", "") { showAdd(n) }; row(body, "Note", "") { newNote(n, false) }; row(body, "Checklist", "") { newNote(n, true) }
            return PageScroll(this).apply { addView(body) }
        }
        // A full page still leaves "add" in sight under it.
        val whole = root.height - high - extra() - kit.px(60 + 14 + 54)
        for (w in mine) {
            if (w.kind != null) { body.addView(WidgetCell(kit, own.view(w.kind, w.id), w, ::widgetMenu) {}, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.px(26) }); continue }
            val info = widgets.getAppWidgetInfo(w.id)
            // Widgets that know Alitaptap (Pocket) dress for this theme.
            if (info != null && widgets.getAppWidgetOptions(w.id).getString("theme") != kit.th.id) widgets.updateAppWidgetOptions(w.id, Bundle().apply { putString("theme", kit.th.id) })
            val v: View = if (info != null) host.createView(applicationContext, w.id, info).apply { setPadding(0, 0, 0, 0) } else kit.text("Unavailable", 17f, kit.th.muted).apply { gravity = Gravity.CENTER }
            val cell = WidgetCell(kit, v, w, ::widgetMenu) { stopResize() }
            // A widget with a list is as tall as its rows, up to a whole page, unless its size was chosen by hand.
            if (!w.sized) { cell.most = whole; cell.fitted = { savePage(cell) } }
            body.addView(cell, LinearLayout.LayoutParams(-1, if (w.h == Placed.FULL) whole else kit.px(w.h)).apply { bottomMargin = kit.px(14) })
        }
        body.addView(kit.text("add", 17f, kit.th.muted, 54f).apply { setPadding(kit.px(11), 0, kit.px(30), 0); contentDescription = "Add a widget"; setOnClickListener { showAdd(n) } }, LinearLayout.LayoutParams(-2, kit.px(54)))
        return PageScroll(this).apply { addView(body) }
    }
    private fun widgetMenu(c: WidgetCell) {
        val p = store.pages.indexOfFirst { r -> r.any { it.id == c.item.id } }; if (p < 0) return; val i = store.pages[p].indexOfFirst { it.id == c.item.id }
        fun move(d: Int) { store.pages = store.pages.mapIndexed { q, r -> if (q == p) r.toMutableList().apply { add(i + d, removeAt(i)) } else r }; fillPages() }
        val kind = c.item.kind; val items = ArrayList<Item>()
        if (kind == null) { items += Item("Resize") { sizing = c; c.resizing = true }; if (c.item.h != Placed.FULL) items += Item("Full page") { c.item.h = Placed.FULL; c.item.sized = true; savePage(c); fillPages() }; if (c.item.sized && c.list() != null) items += Item("Fit") { c.item.h = (c.height / kit.u).roundToInt(); c.item.sized = false; savePage(c); fillPages() } } else if (kind == Locals.TODO) items += Item("Rename") { own.rename(c.item.id) }
        if (i > 0) items += Item("Move up") { move(-1) }
        if (i < store.pages[p].size - 1) items += Item("Move down") { move(1) }
        fun remove() { store.pages = store.pages.map { r -> r.filter { it.id != c.item.id } }; if (kind == null) host.deleteAppWidgetId(c.item.id) else own.removed(kind, c.item.id); fillPages() }
        // A to-do list goes with its widget. The others keep what they hold for when they're added again.
        items += Item("Remove", kit.th.red) { if (kind == Locals.TODO && own.holds(c.item.id)) menu(c, emptyList(), listOf(Item("Keep") {}, Item("Delete for good", kit.th.red) { remove() })) else remove() }
        menu(c, emptyList(), items)
    }

    // ---- notes

    private fun newNote(n: Int, list: Boolean) = edit(n, Note("", if (list) emptySet() else null), 0, store.notes(n), 0)
    /** at: where the cursor goes, below zero to only read, or NEW_LINE for one more line in a checklist. */
    private fun showNote(n: Int, i: Int, at: Int) {
        val all = store.notes(n); val x = all.getOrNull(i) ?: return; val more = at == NotesPage.NEW_LINE
        edit(n, if (more) Note(x.text + "\n", x.ticks) else x, if (more) x.text.length + 1 else at, all - x, i)
    }
    private fun edit(n: Int, x: Note, at: Int, others: List<Note>, i: Int) {
        if (overs.isNotEmpty()) return
        val v = NoteEditor(kit, x, at, maxOf(kit.px(50), top + kit.px(2)), { close() }) { now -> store.setNotes(n, if (now == null) others else others.toMutableList().apply { add(i, now) }) }
        v.inset(bottom); push(Over("note", v) { v.saveNow(); if (x.text.isEmpty()) redraw(n, 0) else redraw(n) })
    }
    private fun noteMenu(n: Int, i: Int, v: View, all: List<View>) {
        val l = store.notes(n); val x = l.getOrNull(i) ?: return
        fun put(now: List<Note>) { store.setNotes(n, now); redraw(n) }
        fun swap(now: Note?) = put(l.toMutableList().apply { if (now == null) removeAt(i) else set(i, now) })
        fun move(d: Int) = put(l.toMutableList().apply { add(i + d, removeAt(i)) })
        val items = arrayListOf(Item(if (x.ticks == null) "Make checklist" else "Make note") { swap(x.flipped()) })
        if (!x.ticks.isNullOrEmpty()) items += Item("Remove ticked") { swap(x.unticked()) }
        if (i > 0) items += Item("Move up") { move(-1) }
        if (i < l.size - 1) items += Item("Move down") { move(1) }
        // Nothing brings a note back, so this asks once more.
        items += Item("Delete", kit.th.red) { menu(v, all, listOf(Item("Keep") {}, Item("Delete for good", kit.th.red) { swap(null) })) }
        menu(v, all, items)
    }

    private fun showAdd(n: Int) {
        val cover = FrameLayout(this).apply { isClickable = true; setOnClickListener { close() } }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isClickable = true; setBackgroundColor(kit.th.panel) }
        panel.addView(View(this).apply { setBackgroundColor(kit.th.rule) }, LinearLayout.LayoutParams(-1, kit.px(1)))
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.px(29), kit.px(24), kit.px(29), 0); addView(kit.text("ADD", 17f, line = 24f).apply { letterSpacing = .06f }) }; rule(head, 12, 0); panel.addView(head)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.px(29), kit.px(12), kit.px(29), nav + kit.px(24)) }
        panel.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(list) })
        for ((kind, name) in Locals.ALL) row(list, name, "") { addOwn(n, kind) }
        rule(list, 8, 8)
        cover.addView(panel, kit.at(-1, -1, t = kit.px(268))); push(Over("add", cover), 80f)
        thread {
            val um = getSystemService(UserManager::class.java)
            val groups = um.userProfiles.flatMap { widgets.getInstalledProvidersForProfile(it) }.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.groupBy { it.provider.packageName to it.profile }
                .map { (k, v) -> (try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(k.first, 0)).toString() } catch (e: Exception) { k.first }) to v }.sortedBy { it.first.lowercase() }
            main.post { for ((name, all) in groups) {
                val inside = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(kit.px(18), 0, 0, kit.px(10)) }
                row(list, name, "${all.size}") {
                    if (inside.childCount == 0) for (w in all) inside.addView(option(n, w))
                    inside.visibility = if (inside.visibility == View.GONE) View.VISIBLE else View.GONE
                }
                list.addView(inside)
            } }
        }
    }
    private fun option(n: Int, w: AppWidgetProviderInfo) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = kit.px(64)
        addView(kit.text(w.loadLabel(packageManager), 17f, kit.th.main).apply { isSingleLine = false; maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
        val pic = try { w.loadPreviewImage(context, 0) ?: w.loadIcon(context, 0) } catch (e: Exception) { null }
        addView(ImageView(context).apply { setImageDrawable(pic); scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(0, kit.px(6), 0, kit.px(6)) }, LinearLayout.LayoutParams(kit.px(120), kit.px(72)).apply { leftMargin = kit.px(12) })
        setOnClickListener { startAdd(n, w) }
    }

    // Adding: Android may ask to allow it, then the widget may have its own setup screen.
    private fun startAdd(n: Int, w: AppWidgetProviderInfo) {
        while (overs.lastOrNull()?.kind == "add") close(false)
        val id = host.allocateAppWidgetId(); store.pending = "$id $n"
        if (widgets.bindAppWidgetIdIfAllowed(id, w.profile, w.provider, null)) setup(id)
        else try { startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, w.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, w.profile), BIND) } catch (_: RuntimeException) { finishAdd(false) }
    }
    private fun setup(id: Int) {
        val info = widgets.getAppWidgetInfo(id) ?: return finishAdd(false)
        val optional = Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) return finishAdd(true)
        try { host.startAppWidgetConfigureActivityForResult(this, id, 0, CONFIGURE, null) } catch (_: RuntimeException) { finishAdd(false) }
    }
    private fun addOwn(n: Int, kind: String) {
        while (overs.lastOrNull()?.kind == "add") close(false)
        val id = minOf(0, store.pages.flatten().minOfOrNull { it.id } ?: 0) - 1
        store.pages = store.pages.mapIndexed { i, p -> if (i == n) p + Placed(id, 0, kind) else p }; fillPages(); pager.go(n + 1, false)
        scroller(n + 1)?.let { s -> s.post { s.fullScroll(View.FOCUS_DOWN) } }
    }
    private fun finishAdd(ok: Boolean) {
        val (id, n) = store.pending?.split(" ")?.map { it.toInt() } ?: return; store.pending = null
        val info = widgets.getAppWidgetInfo(id)
        if (!ok || info == null || store.notes(n).isNotEmpty()) { host.deleteAppWidgetId(id); return }
        val h = (info.minHeight / kit.u).roundToInt().coerceIn(64, 600)
        // Android may give out the number of a widget whose app was removed, so an old entry with it has to go.
        store.pages = store.pages.map { p -> p.filter { it.id != id } }.mapIndexed { i, p -> if (i == n) p + Placed(id, h) else p }; fillPages(); pager.go(n + 1, false)
        (pager.getChildAt(n + 1) as? PageScroll)?.let { s -> s.post { s.fullScroll(View.FOCUS_DOWN) } }
    }
    @Deprecated("Deprecated in Java") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val id = store.pending?.substringBefore(" ")?.toIntOrNull() ?: return
        if (req == BIND) { if (res == RESULT_OK) setup(id) else finishAdd(false) } else if (req == CONFIGURE) finishAdd(res == RESULT_OK)
    }
    /** Ids Android still holds for widgets that are on no page. */
    private fun dropLostWidgets() { val keep = store.pages.flatten().map { it.id } + listOfNotNull(store.pending?.substringBefore(" ")?.toIntOrNull()); host.appWidgetIds.filter { it !in keep }.forEach { host.deleteAppWidgetId(it) } }

    private companion object { const val BIND = 1; const val CONFIGURE = 2 }
}
