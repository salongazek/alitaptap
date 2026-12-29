package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import kotlin.concurrent.thread

/** Small dot digits: the time on the left and the charge on the right, above the big battery. */
@SuppressLint("ViewConstructor")
class MiniRow(private val kit: Kit) : View(kit.ctx) {
    var time = ""; set(v) { if (field != v) { field = v; contentDescription = v; invalidate() } }
    var level = 0; set(v) { if (field != v) { field = v; invalidate() } }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun width(s: String, d: Dots.Spec) = s.sumOf { Digits.cols(it, d) + 2 } * d.cell - 2 * d.cell
    override fun onDraw(c: Canvas) {
        val s = Digits.mini(kit.u); val pct = "$level%"
        put(c, time, kit.px(29), s, "t"); put(c, pct, this.width - kit.px(29) - width(pct, s), s, "p")
    }
    private fun put(c: Canvas, text: String, x0: Int, s: Dots.Spec, name: String) {
        var x = x0
        Digits.get(kit, "mini$name", s, text).forEachIndexed { i, g -> val o = (Dots.HALO * s.cell + g.margin).toFloat(); c.drawBitmap(g.bmp, x - o, -o, paint); x += (Digits.cols(text[i], s) + 2) * s.cell }
    }
}

/** The big battery shown while charging. Loose dots drift in and join the charge, and a soft light moves through it. */
@SuppressLint("ViewConstructor")
class BatteryView(private val kit: Kit, private val style: Style, private val live: () -> Boolean) : View(kit.ctx) {
    var level = 0; set(v) { if (field != v) { field = v; glow = null; contentDescription = "Battery $v%, charging"; invalidate() } }
    private val spec = Digits.battery(style, kit.u); private var cell: Cell? = null; private var glow: Bitmap? = null; private var shell: Digits.Glyph? = null
    private val born = SystemClock.uptimeMillis(); private var waiting = false; private var x0 = 0; private var y0 = 0
    private val pen = Paint().apply { strokeCap = Paint.Cap.SQUARE; style = Paint.Style.STROKE; strokeWidth = spec.dot.toFloat() }
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG)
    private var points = emptyArray<FloatArray>(); private val count = IntArray(STEPS + 1)
    private val next = Runnable { waiting = false; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val c = w / spec.cell; val r = h / spec.cell; glow = null; shell = null; cell = null; if (c < 9 || r < 9) return
        val m = Cell(c, r, style == Style.STACK, spec.n); cell = m; x0 = (w - c * spec.cell) / 2; y0 = 0
        points = Array(STEPS + 1) { FloatArray((m.light.size + m.loose.size / 3) * 2) }
        thread { val g = Digits.shell(kit, style, m, spec); post { if (cell === m) { shell = g; invalidate() } } }
    }
    override fun onDetachedFromWindow() { removeCallbacks(next); waiting = false; super.onDetachedFromWindow() }
    private val foot get() = 2 * spec.cell
    private fun x(m: Cell, i: Float, j: Float) = x0 + foot + (if (m.upright) j else i) * spec.pitch
    private fun y(m: Cell, i: Float, j: Float) = if (m.upright) y0 + m.rows * spec.cell - foot - (i + 1) * spec.pitch else y0 + foot + j * spec.pitch

    override fun onDraw(c: Canvas) {
        val m = cell ?: return; val g = shell ?: return; val moving = level < 100 && ValueAnimator.areAnimatorsEnabled()
        val t = if (moving) (SystemClock.uptimeMillis() - born) / 1000f else -1f; val o = Dots.HALO * spec.cell + g.margin
        if (kit.th.glow) { val b = glow ?: shine(m).also { glow = it }; if (moving) soft.alpha = (255 * (t / 1.3f).coerceAtMost(1f)).toInt() else soft.alpha = 255; c.drawBitmap(b, null, Rect(-EDGE * SMALL, -EDGE * SMALL, (b.width - EDGE) * SMALL, (b.height - EDGE) * SMALL), soft); soft.alpha = 255 }
        c.drawBitmap(g.bmp, (x0 - o).toFloat(), (y0 - o).toFloat(), soft)
        count.fill(0); m.frame(level, t); val half = spec.dot / 2f
        fun put(i: Float, j: Float, a: Float) { val s = (a * STEPS + .5f).toInt().coerceAtMost(STEPS); if (s <= 0) return; val n = count[s]; points[s][n] = x(m, i, j) + half; points[s][n + 1] = y(m, i, j) + half; count[s] = n + 2 }
        for (i in 0 until m.along) for (j in 0 until m.across) put(i.toFloat(), j.toFloat(), m.light[i * m.across + j])
        for (q in 0 until m.loose.size / 3) put(m.loose[q * 3], m.loose[q * 3 + 1], m.loose[q * 3 + 2])
        for (s in 1..STEPS) if (count[s] > 0) { pen.color = Theme.alpha(kit.th.digit, s / STEPS.toFloat()); c.drawPoints(points[s], 0, count[s], pen) }
        if (moving && !waiting && live()) { waiting = true; postDelayed(next, 33) }
    }
    /** The light around the charge. It only changes with the level, so it's kept. */
    private fun shine(m: Cell): Bitmap {
        val w = width / SMALL + 2 * EDGE; val h = height / SMALL + 2 * EDGE; val a = IntArray(w * h); m.frame(level, -1f)
        for (i in 0 until m.along) for (j in 0 until m.across) if (m.light[i * m.across + j] > .3f) {
            val x = EDGE + x(m, i.toFloat(), j.toFloat()).toInt() / SMALL; val y = EDGE + y(m, i.toFloat(), j.toFloat()).toInt() / SMALL
            for (q in y..y + 1) for (z in x..x + 1) if (q in 0 until h && z in 0 until w) a[q * w + z] = 200
        }
        val k = kit.u / 2.5f / SMALL; val near = Dots.blur(a, w, h, 8 * k); val far = Dots.blur(a, w, h, 20 * k); val rgb = kit.th.digit and 0xffffff
        return Bitmap.createBitmap(IntArray(a.size) { (minOf(255, (near[it] * .5f + far[it] * .3f).toInt()) shl 24) or rgb }, w, h, Bitmap.Config.ARGB_8888)
    }
    private companion object { const val STEPS = 14; const val SMALL = 3; const val EDGE = 24 }
}
