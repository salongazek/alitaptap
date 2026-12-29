package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** Sizes are drawn on a 432 wide screen; u is how many pixels one of those units is here. scale is the chosen text size. */
class Kit(val ctx: Context, val th: Theme, val u: Float, val scale: Float) {
    /** Rows close up half as much as the text shrinks, so they stay easy to tap. */
    val gap = .5f + .5f * scale
    fun type(size: Float) = maxOf(size * scale, minOf(size, 11f)) * u
    fun px(v: Float) = (v * u).roundToInt()
    fun px(v: Int) = px(v.toFloat())
    @SuppressLint("SetTextI18n")
    fun text(s: String, size: Float, color: Int = th.main, line: Float = 0f): TextView = TextView(ctx).apply {
        text = s; tag = size; setTextSize(0, type(size)); setTextColor(color); typeface = medium(ctx); includeFontPadding = false
        isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
        if (th.glow && color == th.main) setShadowLayer(7 * u, 0f, 0f, Theme.alpha(th.main, .28f))
        if (line > 0) height = px(line)
    }
    fun rule() = object : View(ctx) {
        val p = Paint().apply { color = th.rule; strokeWidth = u; style = Paint.Style.STROKE; pathEffect = DashPathEffect(floatArrayOf(3 * u, 2 * u), 0f) }
        override fun onDraw(c: Canvas) = c.drawLine(0f, height / 2f, width.toFloat(), height / 2f, p)
    }
    fun at(w: Int, h: Int, gravity: Int = Gravity.TOP or Gravity.LEFT, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
        FrameLayout.LayoutParams(w, h, gravity).apply { setMargins(l, t, r, b) }

    companion object {
        const val FILL = -1; const val WRAP = -2
        private var med: Typeface? = null; private var bold: Typeface? = null
        fun medium(c: Context) = med ?: c.resources.getFont(R.font.geist_medium).also { med = it }
        fun bold(c: Context) = bold ?: c.resources.getFont(R.font.geist_bold).also { bold = it }
    }
}

/** The line a slider runs on. */
class Track(private val kit: Kit) : Drawable() {
    private val p = Paint().apply { color = kit.th.rule }
    override fun draw(c: Canvas) { val y = bounds.exactCenterY(); c.drawRect(bounds.left.toFloat(), y - kit.u, bounds.right.toFloat(), y + kit.u, p) }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Builds and keeps the clock's digits as pictures. */
object Digits {
    class Glyph(val bmp: Bitmap, val margin: Int)
    private val cache = object : LruCache<String, Glyph>(20 shl 20) { override fun sizeOf(k: String, v: Glyph) = v.bmp.byteCount }
    fun spec(s: Style, u: Float): Dots.Spec {
        val k = u / 2.5f; fun r(v: Int) = (v * k).roundToInt().coerceAtLeast(1)
        return when (s) { Style.READOUT -> Dots.Spec(10, 16, 3, r(6), r(4)); Style.STACK -> Dots.Spec(12, 19, 5, r(6), r(4)); Style.FIREFLIES -> Dots.Spec(9, 14, 3, r(4), r(3)) }
    }
    /** The battery's dots are the clock's dots. */
    fun battery(s: Style, u: Float) = spec(s, u).let { Dots.Spec(0, 0, 3, it.pitch, it.dot) }
    fun shell(kit: Kit, style: Style, m: Cell, s: Dots.Spec): Glyph {
        val key = "${kit.th.id} shell${style.id} ${m.cols} ${m.rows} ${s.cell}"; cache.get(key)?.let { return it }
        return picture(kit, m.shell(), m.cols, Dots.Spec(m.cols, m.rows, s.n, s.pitch, s.dot), 3, false).also { cache.put(key, it) }
    }
    fun mini(u: Float) = (u / 2.5f).let { k -> Dots.Spec(9, 14, 2, (4 * k).roundToInt().coerceAtLeast(2), (3 * k).roundToInt().coerceAtLeast(1)) }
    /** For one big letter, a little wider than a digit so W and M fit. */
    fun letter(u: Float) = (u / 2.5f).let { k -> Dots.Spec(24, 32, 1, (5 * k).roundToInt().coerceAtLeast(2), (4 * k).roundToInt().coerceAtLeast(1), clean = true) }
    fun cols(ch: Char, s: Dots.Spec) = if (ch == ':') 3 else s.cols
    /** One glyph per position, so the same digit never looks the same twice. */
    fun get(kit: Kit, style: Style, text: String) = get(kit, style.id, spec(style, kit.u), text)
    fun get(kit: Kit, name: String, s: Dots.Spec, text: String): List<Glyph> {
        val face = Kit.bold(kit.ctx)
        val keys = text.mapIndexed { i, ch -> "${kit.th.id} $name${s.cell} $i $ch" }
        return text.indices.toList().parallelStream().map { i -> cache.get(keys[i]) ?: make(face, kit, s, text[i], "$name-$i-${text[i]}".hashCode()).also { cache.put(keys[i], it) } }.toArray().map { it as Glyph }
    }
    private fun make(face: Typeface, kit: Kit, s: Dots.Spec, ch: Char, seed: Int): Glyph {
        val cols = cols(ch, s); return picture(kit, cover(face, ch, cols, s.rows), cols, s, seed, ch == ':')
    }
    private fun picture(kit: Kit, cover: Array<FloatArray>, cols: Int, s: Dots.Spec, seed: Int, solid: Boolean): Glyph {
        val k = kit.u / 2.5f; val margin = if (kit.th.glow) (44 * k).toInt() else (8 * k).toInt()
        val alpha = Dots.paint(cover, cols, s, margin, seed, solid)
        val w = (cols + 2 * Dots.HALO) * s.cell + 2 * margin; val h = alpha.size / w
        val a = if (kit.th.glow) Dots.glow(alpha, w, h, k) else Dots.soak(alpha, w, h, k); val rgb = kit.th.digit and 0xffffff
        return Glyph(Bitmap.createBitmap(IntArray(a.size) { (a[it] shl 24) or rgb }, w, h, Bitmap.Config.ARGB_8888), margin)
    }
    private fun cover(face: Typeface, ch: Char, cols: Int, rows: Int): Array<FloatArray> {
        val q = 16; val w = cols * q; val h = rows * q
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = h * 1.18f; color = Color.WHITE }
        val zero = Rect(); val me = Rect(); p.getTextBounds("0", 0, 1, zero); p.getTextBounds("$ch", 0, 1, me)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawText("$ch", (w - me.width()) / 2f - me.left, (h - zero.height()) / 2f - zero.top, p)
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        return Array(rows) { y -> FloatArray(cols) { x -> var t = 0; for (j in 0 until q) for (i in 0 until q) t += px[(y * q + j) * w + x * q + i] ushr 24; t / (255f * q * q) } }
    }
}

@SuppressLint("ViewConstructor")
class ClockView(private val kit: Kit, private val style: Style) : View(kit.ctx) {
    var time = ""; set(v) { if (field != v) { field = v; contentDescription = if (v.contains(":")) v else v.chunked(2).joinToString(":"); invalidate() } }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    override fun onDraw(c: Canvas) {
        val s = Digits.spec(style, kit.u); val gl = Digits.get(kit, style, time); val k = kit.u / 2.5f
        val (x0, y0) = when (style) { Style.READOUT -> 72 to 250; Style.STACK -> 150 to 190; Style.FIREFLIES -> 75 to 1130 }
        var x = 0; var y = 0
        gl.forEachIndexed { i, g ->
            if (style == Style.STACK && i == 2) { x = 0; y = s.rows * s.cell + (70 * k).roundToInt() }
            val o = Dots.HALO * s.cell + g.margin
            c.drawBitmap(g.bmp, (x0 * k).roundToInt() + x - o.toFloat(), (y0 * k).roundToInt() + y - o.toFloat(), paint)
            x += (Digits.cols(time[i], s) + 2) * s.cell
        }
    }
}

/** The fireflies: one light for each waiting notification. */
@SuppressLint("ViewConstructor")
class SkyView(private val kit: Kit, private val lights: List<Pair<String, Boolean>>, private val sky: Sky) : View(kit.ctx) {
    private val paint = Paint()
    override fun onDraw(c: Canvas) {
        val shown = lights.takeLast(Sky.MAX); val spots = sky.place(shown.map { it.first }); val k = kit.u / 2.5f
        c.save(); c.scale(k, k)
        shown.forEachIndexed { i, (key, call) -> val (x, y) = spots.getValue(key); val (r, a) = Sky.size(shown.size - 1 - i); light(c, Random(key.hashCode()), x, y, r, a, if (call) kit.th.amber else kit.th.digit) }
        c.restore()
    }
    private fun light(c: Canvas, rnd: Random, x: Float, y: Float, rad: Float, al: Float, col: Int) {
        if (kit.th.glow) {
            val stops = floatArrayOf(0f, .2f, .4f, .6f, .8f, 1f)
            paint.shader = RadialGradient(x, y, rad * 2, IntArray(6) { Theme.alpha(col, .34f * al * (1 - stops[it]).pow(2.6f)) }, stops, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, rad * 2, paint); paint.shader = null
        }
        val n = (rad * 1.5f / 6).toInt(); val gx = (x / 6).roundToInt() * 6f; val gy = (y / 6).roundToInt() * 6f
        for (a in -n..n) for (b in -n..n) {
            val q = hypot(a * 6f, b * 6f) / rad
            val chance = if (q < .45f) 1f else if (q < 1f) 1 - (q - .45f) * 1.45f else .07f * (1.5f - q) * 2
            if (rnd.nextFloat() < chance) { paint.color = Theme.alpha(col, al * if (q < 1) 1 - .35f * q else .5f); c.drawRect(gx + a * 6, gy + b * 6, gx + a * 6 + 4, gy + b * 6 + 4, paint) }
        }
    }
}

/** Little squares for the lights beside an app's name. */
@SuppressLint("ViewConstructor")
class Marks(private val kit: Kit, private val calls: List<Boolean>) : View(kit.ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(kit.px(8 * calls.size + 7 * (calls.size - 1) + 18), kit.px(26))
    override fun onDraw(c: Canvas) = calls.forEachIndexed { i, call ->
        val x = (9 + 15 * i) * kit.u; val y = 9 * kit.u; val s = 8 * kit.u
        p.color = if (call) kit.th.amber else kit.th.digit
        if (kit.th.glow) p.setShadowLayer(7 * kit.u, 0f, 0f, p.color)
        c.drawRect(x, y, x + s, y + s, p)
    }
}

/** Home in one of its three styles. Settings draws this same view small. */
@SuppressLint("ViewConstructor", "RtlHardcoded")
class HomeView(
    ctx: Context, th: Theme, private val style: Style, w: Int, h: Int, extraBottom: Int,
    favs: List<Fav>, lights: List<Light>, private val h24: Boolean, sky: Sky, lightKey: (Light) -> String?,
    scale: Float, tap: ((Fav) -> Unit)? = null, hold: ((Fav, View) -> Unit)? = null,
    /** The percentage while charging: a big battery takes the clock's place and the time moves above it. */
    charge: Int? = null, live: () -> Boolean = { false },
) : FrameLayout(ctx) {
    private val kit = Kit(ctx, th, minOf(w / 432f, (h - extraBottom) / 860f), scale)
    private val clock = if (charge == null) ClockView(kit, style) else null
    private val mini = if (charge != null) MiniRow(kit) else null
    private val battery = if (charge != null) BatteryView(kit, style, live) else null
    private val dates: List<TextView>
    val rows = ArrayList<View>()
    var time = ""; private set

    init {
        clipChildren = false
        val u = kit.u; val hu = (h - extraBottom) / u
        fun bottom(v: Float) = extraBottom + kit.px(v)
        val waiting = lights.groupBy(lightKey)
        if (style == Style.FIREFLIES) addView(SkyView(kit, lights.map { it.key to it.call }, sky), kit.at(Kit.FILL, Kit.FILL))
        clock?.let { addView(it, kit.at(Kit.FILL, Kit.FILL)) }
        if (mini != null && battery != null) {
            addView(mini, kit.at(Kit.FILL, kit.px(48), t = kit.px(68)))
            addView(battery, when (style) {
                Style.READOUT -> kit.at(kit.px(374), kit.px(112), l = kit.px(29), t = kit.px(134))
                Style.STACK -> kit.at(kit.px(250), kit.px(420), Gravity.TOP or Gravity.CENTER_HORIZONTAL, t = kit.px(146))
                Style.FIREFLIES -> kit.at(kit.px(200), kit.px(76), l = kit.px(29), t = kit.px(444))
            }); charge(charge!!)
        }
        dates = when (style) {
            Style.READOUT -> listOf(kit.text("", 17f, line = 24f).also { addView(it, kit.at(Kit.WRAP, Kit.WRAP, l = kit.px(29), t = kit.px(262))) })
            Style.STACK -> listOf(kit.text("", 18f, line = 25f).also { addView(it, kit.at(Kit.WRAP, Kit.WRAP, Gravity.CENTER_HORIZONTAL, t = kit.px(592))) })
            Style.FIREFLIES -> List(2) { i -> kit.text("", 17f, line = 27.2f).also { addView(it, kit.at(Kit.WRAP, Kit.WRAP, Gravity.RIGHT, r = kit.px(29), t = kit.px(480.2f + 27.2f * (i - 1) * kit.gap - 27.2f * (1 - kit.gap) / 2))) } }
        }
        val n = favs.size; val lines = if (style == Style.STACK) (n + 1) / 2 else n
        val (base, low, top) = when (style) { Style.READOUT -> Triple(58f, 86f, 310f); Style.STACK -> Triple(60f, 90f, 632f); Style.FIREFLIES -> Triple(48f, 78f, 520f) }.let { Triple(it.first * kit.gap, it.second, it.third) }
        val step = if (lines == 0) base else minOf(base, (hu - low - top) / lines); val size = when (style) { Style.READOUT -> 25f; Style.STACK -> 22f; Style.FIREFLIES -> 23f }
        // Stack's two columns sit in the middle as one block, whatever the text size and however long the names are.
        val most = (w - kit.px(96)) / 2; val pen = android.graphics.Paint().apply { typeface = Kit.medium(ctx); textSize = kit.type(size) }
        fun wide(side: Int) = favs.filterIndexed { i, _ -> i % 2 == side }.maxOfOrNull { pen.measureText(it.name).roundToInt() + kit.px(24) } ?: 0
        val second = minOf(most, maxOf((most * scale).roundToInt(), wide(0))); val rest = w - kit.px(60) - second; val block = if (n > 1) second + minOf(rest, wide(1)) else minOf(most, wide(0)); val first = (w - block) / 2
        favs.forEachIndexed { i, f ->
            val calls = if (style == Style.FIREFLIES) waiting[f.key].orEmpty().map { it.call } else emptyList()
            val quiet = style == Style.FIREFLIES && calls.isEmpty() && favs.any { it.key in waiting }
            val t = kit.text(f.name, size, if (quiet) th.muted else th.main, step); val line = if (style == Style.STACK) i / 2 else i
            val b = bottom(low + (lines - 1 - line) * step)
            // Room on the left keeps the letters' glow from being cut off.
            t.setPadding(kit.px(12), 0, kit.px(12), 0); t.minWidth = kit.px(150)
            when (style) {
                Style.STACK -> { t.minWidth = 0; t.maxWidth = if (i % 2 == 0) most else rest; addView(t, kit.at(Kit.WRAP, Kit.WRAP, Gravity.BOTTOM or Gravity.LEFT, l = first + second * (i % 2), b = b)) }
                else -> { t.maxWidth = w - kit.px(if (style == Style.FIREFLIES) 110 else 34); addView(t, kit.at(Kit.WRAP, Kit.WRAP, Gravity.BOTTOM or Gravity.LEFT, l = kit.px(17), b = b)) }
            }
            if (calls.isNotEmpty()) addView(Marks(kit, calls.takeLast(5)).also { rows += it }, kit.at(Kit.WRAP, Kit.WRAP, Gravity.BOTTOM or Gravity.RIGHT, r = kit.px(20), b = b + (kit.px(step) - kit.px(26)) / 2))
            if (tap != null) t.setOnClickListener { tap(f) }
            if (hold != null) t.setOnLongClickListener { hold(f, t); true }
            rows += t
        }
        tick()
    }

    /** The new percentage, without drawing Home again. */
    fun charge(level: Int) { mini?.level = level; battery?.level = level }
    /** Starts the battery moving again after something covered it. */
    fun wake() { battery?.invalidate() }
    fun fadeClock() = listOfNotNull(clock, mini, battery).forEach { it.alpha = 0f; it.animate().alpha(1f).setDuration(260).start() }

    fun tick() {
        val now = LocalDateTime.now(); val loc = Locale.getDefault()
        val hour = if (h24) now.hour else (now.hour + 11) % 12 + 1
        val line = (if (h24) "%02d:%02d" else "%d:%02d").format(Locale.ROOT, hour, now.minute); mini?.time = line; time = line
        clock?.time = if (style == Style.STACK) "%02d%02d".format(Locale.ROOT, hour, now.minute) else line
        fun d(skeleton: String) = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(loc, skeleton), loc).format(now)
        val s = if (style == Style.FIREFLIES) listOf(d("EEEE"), d("MMMMd")) else listOf(d("EEEEMMMMd"))
        dates.forEachIndexed { i, t -> if (t.text != s[i]) t.text = s[i] }
    }
}
