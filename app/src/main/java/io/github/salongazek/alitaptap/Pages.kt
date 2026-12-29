package io.github.salongazek.alitaptap

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.AbsListView
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Home and the pages side by side. Swiping up on Home opens all apps. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Pager(ctx: Context, private val swipeUp: () -> Unit, private val holdEmpty: (Int) -> Unit, private val turned: (Int) -> Unit) : ViewGroup(ctx) {
    var page = 0; private set
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop; private val fling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 4
    private var x0 = 0f; private var y0 = 0f; private var from = 0; private var dragging = false; private var up = false
    private var speed: VelocityTracker? = null; private var anim: ValueAnimator? = null
    private val hold = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() { override fun onLongPress(e: MotionEvent) { if (!dragging && !up) holdEmpty(page) } })

    override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, h); for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { for (i in 0 until childCount) getChildAt(i).layout(i * (r - l), 0, (i + 1) * (r - l), b - t); if (anim?.isRunning != true && !dragging) scrollX = page * (r - l) }
    override fun shouldDelayChildPressedState() = false

    fun go(p: Int, animate: Boolean = true) {
        page = p.coerceIn(0, maxOf(0, childCount - 1)); turned(page); anim?.cancel(); val to = page * width
        if (!animate || width == 0) { scrollX = to; return }
        anim = ValueAnimator.ofInt(scrollX, to).apply { duration = 220; interpolator = DecelerateInterpolator(1.6f); addUpdateListener { scrollX = it.animatedValue as Int }; start() }
    }
    private fun watch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; up = false; dragging = false; if (anim?.isRunning == true) { anim?.cancel(); dragging = true }; from = scrollX; speed?.recycle(); speed = VelocityTracker.obtain() }
            MotionEvent.ACTION_MOVE -> if (!dragging && !up) {
                val dx = e.x - x0; val dy = e.y - y0
                if (abs(dx) > slop && abs(dx) > abs(dy)) { dragging = true; x0 += if (dx > 0) slop else -slop } else if (page == 0 && dy < -slop && -dy > abs(dx)) { up = true; swipeUp() }
            }
        }
        speed?.addMovement(e)
        return dragging || up
    }
    override fun onInterceptTouchEvent(e: MotionEvent) = watch(e)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        hold.onTouchEvent(e); if (e.actionMasked != MotionEvent.ACTION_DOWN) watch(e) // DOWN was already seen while intercepting
        if (!dragging) return true
        if (e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_UP) {
            val want = from - (e.x - x0); val end = (childCount - 1) * width
            scrollX = (if (want < 0) want / 4 else if (want > end) end + (want - end) / 4 else want).toInt()
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            speed?.computeCurrentVelocity(1000); val v = speed?.xVelocity ?: 0f; val moved = scrollX - page * width; dragging = false
            go(if (v > fling && moved < 0) page - 1 else if (v < -fling && moved > 0) page + 1 else if (abs(moved) > width / 4) page + (if (moved > 0) 1 else -1) else page)
        }
        return true
    }
}

/** A page that scrolls. It leaves the finger to a widget's own list when that list can scroll. */
@SuppressLint("ViewConstructor")
class PageScroll(ctx: Context) : ScrollView(ctx) {
    var locked = false
    init { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }
    private fun listAt(v: View, x: Int, y: Int, size: Float = 1f): View? {
        if (v is AbsListView && (v.canScrollVertically(1) || v.canScrollVertically(-1))) return v
        if (v !is ViewGroup) return null
        val at = IntArray(2)
        return (0 until v.childCount).firstNotNullOfOrNull { val c = v.getChildAt(it); val s = size * c.scaleX; c.getLocationOnScreen(at); if (c.isShown && x >= at[0] && x < at[0] + c.width * s && y >= at[1] && y < at[1] + c.height * s ) listAt(c, x, y, s) else null }
    }
    private var list: View? = null; private var y0 = 0f
    /** Where to be scrolled to, once there is something to scroll. */
    var start = 0
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(c, l, t, r, b); if (start > 0) { val y = start; start = 0; scrollTo(0, y) } }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (locked) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { list = listAt(this, e.rawX.toInt(), e.rawY.toInt()); y0 = e.y }
        // A list that is already at its end lets the page move on.
        if (e.actionMasked == MotionEvent.ACTION_MOVE && list?.canScrollVertically(if (e.y < y0) 1 else -1) == true) return false
        return super.onInterceptTouchEvent(e)
    }
}

/** One placed widget: hold it for its menu; in resize mode drag the bottom edge.
 * The text size reaches widgets by giving them a bigger space and drawing that smaller. */
@SuppressLint("ViewConstructor")
class WidgetCell(private val kit: Kit, val content: View, val item: Placed, private val held: (WidgetCell) -> Unit, private val resized: (WidgetCell) -> Unit) : FrameLayout(kit.ctx) {
    private val slop = ViewConfiguration.get(kit.ctx).scaledTouchSlop; private var x0 = 0f; private var y0 = 0f; private var h0 = 0; private var fired = false
    private val fire = Runnable { fired = true; performHapticFeedback(0); held(this) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = kit.th.main; strokeWidth = kit.u * 1.5f; style = Paint.Style.STROKE }
    var resizing = false; set(v) { field = v; invalidate() }

    private val scale = if (content is AppWidgetHostView) kit.scale else 1f
    init { addView(content, LayoutParams(-1, -1)); setWillNotDraw(false); content.pivotX = 0f; content.pivotY = 0f; content.scaleX = scale; content.scaleY = scale }
    override fun onMeasure(w: Int, h: Int) {
        // Alitaptap's own widgets are as tall as what they hold.
        if (MeasureSpec.getMode(h) != MeasureSpec.EXACTLY) { content.measure(w, h); setMeasuredDimension(MeasureSpec.getSize(w), content.measuredHeight); return }
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        content.measure(MeasureSpec.makeMeasureSpec((measuredWidth / scale).roundToInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((measuredHeight / scale).roundToInt(), MeasureSpec.EXACTLY))
    }
    /** The most a widget with a list may grow to, or 0 to leave its height alone. Such a widget is as tall as its rows. */
    var most = 0
    var fitted: (() -> Unit)? = null
    private var lastFit = 0; private var fitBefore = 0; private var fitAt = 0L; private var flips = 0
    private val fit = Runnable { need()?.let { if (it < height) become(it) } }
    fun list(v: View = content): ListView? = if (v is ListView) v.takeIf { it.visibility == VISIBLE } else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { list(v.getChildAt(it)) } else null
    /** How tall it has to be to show every row. Rows out of sight count as an average one. */
    private fun need(): Int? {
        val l = list() ?: return null; val n = l.count; val seen = l.childCount; var top = 0; var v: View = l
        while (v !== content) { top += v.top; v = v.parent as? View ?: return null }
        val rows = if (n == 0) 0f else if (seen == 0) n * 40f * kit.u / scale else (0 until seen).sumOf { l.getChildAt(it).height } * n / seen.toFloat()
        val below = maxOf(0, content.height - top - l.height)
        return ((top + l.paddingTop + rows + l.dividerHeight * maxOf(0, n - 1) + l.paddingBottom + below) * scale).roundToInt().coerceIn(kit.px(48), maxOf(kit.px(48), most))
    }
    private fun become(h: Int) {
        if (abs(h - height) < 2) return
        // Some widgets answer every height with another one. Going back and forth is fine, but not without end.
        val now = SystemClock.uptimeMillis(); flips = if (h == fitBefore && now - fitAt < 1500) flips + 1 else 0; if (flips > 5) return
        fitAt = now; fitBefore = lastFit; lastFit = h; item.h = (h / kit.u).roundToInt(); layoutParams.height = h; requestLayout(); fitted?.invoke()
    }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        content.layout(0, 0, content.measuredWidth, content.measuredHeight); if (most == 0 || resizing) return
        // Growing is done at once. Shrinking waits until the rows have settled, longer when there are none yet, so a page being drawn doesn't jump.
        removeCallbacks(fit); val n = need() ?: return
        if (n > height) post { if (most > 0 && !resizing) need()?.let { if (it > height) become(it) } } else if (n < height) postDelayed(fit, if (list()!!.count == 0) 2500L else 300L)
    }
    override fun onDetachedFromWindow() { removeCallbacks(fire); removeCallbacks(fit); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { if (!resizing) tell() }
    fun tell() {
        val v = content as? AppWidgetHostView ?: return; val d = resources.displayMetrics.density * scale; val w = width / d; val h = height / d; if (w <= 0) return
        post { if (Build.VERSION.SDK_INT >= 31) v.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h))) else @Suppress("DEPRECATION") v.updateAppWidgetSize(null, w.toInt(), h.toInt(), w.toInt(), h.toInt()) }
    }
    // Scrolling slowly must not look like a hold: any real movement ends it, and so does having scrolled a moment ago.
    // This sees every touch, also those a widget's own list has taken over.
    private var dragged = false; private var lastDrag = -SETTLE
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; fired = false; dragged = false; removeCallbacks(fire); if (!resizing && e.eventTime - lastDrag > SETTLE) postDelayed(fire, HOLD) }
            MotionEvent.ACTION_MOVE -> { val far = maxOf(abs(e.rawX - x0), abs(e.rawY - y0)); if (far > slop / 3f) removeCallbacks(fire); if (far > slop) dragged = true }
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(fire)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(fire); if (dragged) lastDrag = e.eventTime }
        }
        return super.dispatchTouchEvent(e)
    }
    override fun onInterceptTouchEvent(e: MotionEvent) = fired || resizing
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!resizing) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { y0 = e.rawY; h0 = height; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> { item.h = ((h0 + e.rawY - y0) / kit.u).roundToInt().coerceIn(48, 1200); layoutParams.height = kit.px(item.h); requestLayout() }
            MotionEvent.ACTION_UP -> { tell(); resized(this) }
        }
        return true
    }
    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c); if (!resizing) return
        val i = kit.u; p.style = Paint.Style.STROKE; c.drawRect(i, i, width - i, height - i, p)
        p.style = Paint.Style.FILL; c.drawRect(width / 2f - 22 * i, height - 6 * i, width / 2f + 22 * i, height.toFloat(), p)
    }
    private companion object { const val HOLD = 600L; const val SETTLE = 700L }
}
