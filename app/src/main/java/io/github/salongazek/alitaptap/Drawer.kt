package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import kotlin.math.abs

/** The prompt: a still block for a cursor, never blinking. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class Prompt(private val kit: Kit) : EditText(kit.ctx) {
    private val p = Paint().apply { color = kit.th.main }
    init {
        background = null; setPadding(0, 0, kit.px(16), 0); isCursorVisible = false; includeFontPadding = false; typeface = Kit.medium(context); setTextColor(kit.th.ink); setTextSize(0, kit.type(22f))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        gravity = Gravity.CENTER_VERTICAL; contentDescription = "Search apps"
    }
    override fun onDraw(c: Canvas) {
        super.onDraw(c); val l = layout ?: return; if (!isFocused) return
        val x = l.getPrimaryHorizontal(selectionEnd.coerceAtLeast(0)) + kit.px(3); val y = height / 2f; val k = kit.type(22f) / 22; c.drawRect(x, y - 12 * k, x + 11 * k, y + 12 * k, p)
    }
}

/** The letter under the finger, drawn big beside it. */
@SuppressLint("ViewConstructor")
class Lens(private val kit: Kit) : View(kit.ctx) {
    private var letter = ""; private val pic = Paint(Paint.FILTER_BITMAP_FLAG); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { visibility = GONE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    /** any: some app starts with it. */
    fun show(l: Char, any: Boolean) { animate().cancel(); alpha = 1f; visibility = VISIBLE; pic.alpha = if (any) 255 else 90; if (letter != "$l") letter = "$l"; invalidate() }
    fun hide() { animate().alpha(0f).setStartDelay(280).setDuration(140).withEndAction { visibility = GONE }.start() }
    override fun onDraw(c: Canvas) {
        val e = kit.u; val r = 3 * e; p.style = Paint.Style.FILL; p.color = kit.th.panel; c.drawRoundRect(e, e, width - e, height - e, r, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = e; p.color = kit.th.rule; c.drawRoundRect(e, e, width - e, height - e, r, r, p)
        if (letter.isEmpty()) return
        val s = Digits.letter(kit.u); val g = Digits.get(kit, "lens", s, letter)[0]; c.drawBitmap(g.bmp, (width - g.bmp.width) / 2f, (height - g.bmp.height) / 2f, pic)
    }
}

/** All apps from A to Z, with the search prompt at the bottom. */
@SuppressLint("ViewConstructor", "RtlHardcoded", "ClickableViewAccessibility")
class Drawer(private val kit: Kit, private val apps: List<App>, private val top: Int, private val open: (App) -> Unit, private val hold: (App, View, List<View>) -> Unit, private val shut: () -> Unit) : FrameLayout(kit.ctx) {
    private val list = ListView(kit.ctx); private val found = LinearLayout(kit.ctx).apply { orientation = LinearLayout.VERTICAL }
    private val foot = LinearLayout(kit.ctx).apply { orientation = LinearLayout.VERTICAL }; private val prompt = Prompt(kit)
    private val letters = LinearLayout(kit.ctx).apply { orientation = LinearLayout.VERTICAL }
    private val lens = Lens(kit)
    private var hits: List<App> = emptyList()
    private val slop = ViewConfiguration.get(kit.ctx).scaledTouchSlop * .9f; private var x0 = 0f; private var y0 = 0f; private var closing = false
    private fun letter(a: App) = a.name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'

    init {
        setBackgroundColor(kit.th.bg); isClickable = true
        list.apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipToPadding = false; setPadding(0, maxOf(kit.px(64), top + kit.px(12)), 0, kit.px(12))
            adapter = object : BaseAdapter() {
                override fun getCount() = apps.size
                override fun getItem(i: Int) = apps[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, v: View?, parent: ViewGroup): View {
                    val row = v as? LinearLayout ?: LinearLayout(kit.ctx).apply {
                        setPadding(kit.px(29), 0, kit.px(48), 0); clipToPadding = false
                        addView(kit.text("", 16f, kit.th.muted), LinearLayout.LayoutParams(kit.px(38), kit.px(46.5f * kit.gap))); addView(kit.text("", 21f), LinearLayout.LayoutParams(-1, kit.px(46.5f * kit.gap)))
                    }
                    val a = apps[i]; val l = letter(a)
                    (row.getChildAt(0) as TextView).text = if (i == 0 || letter(apps[i - 1]) != l) "$l" else ""
                    (row.getChildAt(1) as TextView).text = a.name; row.alpha = 1f
                    return row
                }
            }
            setOnItemClickListener { _, _, i, _ -> open(apps[i]) }
            setOnItemLongClickListener { _, v, i, _ -> hold(apps[i], v, (0 until childCount).map { getChildAt(it) }); true }
        }
        val has = apps.map { letter(it) }.toSet(); val all = (if ('#' in has) listOf('#') else emptyList()) + ('A'..'Z') + (has.filter { it != '#' && it !in 'A'..'Z' }.sorted())
        for (l in all) letters.addView(kit.text("$l", 13f, if (l in has) kit.th.dim else Theme.alpha(kit.th.muted, .4f)).apply { gravity = Gravity.CENTER; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(-1, 0, 1f))
        letters.setOnTouchListener { v, e ->
            val i = ((e.y / v.height) * all.size).toInt().coerceIn(0, all.size - 1)
            val at = apps.indexOfFirst { a -> all.indexOf(letter(a)) >= i }.let { if (it < 0) apps.size - 1 else it }
            list.setSelectionFromTop(at, 0)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) lens.hide()
            else { lens.show(all[i], all[i] in has); lens.translationY = (v.top + e.y - lens.height / 2f).coerceIn(top.toFloat(), maxOf(top.toFloat(), (foot.top - lens.height).toFloat())) }
            true
        }
        val line = LinearLayout(kit.ctx).apply { gravity = Gravity.CENTER_VERTICAL; addView(kit.text("~$ ", 22f, kit.th.muted)); addView(prompt, LinearLayout.LayoutParams(0, kit.px(44), 1f)) }
        foot.addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.px(2))); foot.addView(line, LinearLayout.LayoutParams(-1, kit.px(44)).apply { topMargin = kit.px(7) })
        found.visibility = GONE
        addView(list); addView(letters); addView(found); addView(foot); addView(lens, kit.at(kit.px(92), kit.px(92), Gravity.TOP or Gravity.RIGHT, r = kit.px(70)))
        prompt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = search(s.toString())
        })
        prompt.setOnEditorActionListener { _, _, _ -> hits.firstOrNull()?.let(open); true }
    }

    /** bottom: the navigation bar or the keyboard, whichever is taller. */
    fun inset(bottom: Int, keyboard: Boolean) {
        val b = if (keyboard) bottom + kit.px(10) else maxOf(kit.px(20), bottom + kit.px(4)); val f = b + kit.px(53)
        foot.layoutParams = kit.at(-1, -2, Gravity.BOTTOM, l = kit.px(29), r = kit.px(29), b = b)
        list.layoutParams = kit.at(-1, -1, b = f)
        letters.layoutParams = kit.at(kit.px(40), -1, Gravity.RIGHT, t = maxOf(kit.px(130), top), b = f + kit.px(60), r = kit.px(4))
        found.layoutParams = kit.at(-1, -2, Gravity.BOTTOM, l = kit.px(29), r = kit.px(29), b = f + kit.px(14))
    }
    private fun search(q: String) {
        val on = q.isNotBlank(); hits = Search.rank(apps.map { it.name }, q).map { apps[it] }.take(7)
        list.visibility = if (on) GONE else VISIBLE; letters.visibility = list.visibility; found.visibility = if (on) VISIBLE else GONE
        found.removeAllViews()
        // The best match sits right above the prompt, and Go opens it.
        for (a in hits.reversed()) found.addView(kit.text(a.name, 25f, line = 58f * kit.gap).apply {
            val at = a.name.indexOf(q.trim(), ignoreCase = true)
            if (at >= 0) text = SpannableString(a.name).apply { setSpan(ForegroundColorSpan(kit.th.ink), at, at + q.trim().length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
            setOnClickListener { open(a) }; setOnLongClickListener { v -> hold(a, v, (0 until found.childCount).map { found.getChildAt(it) }); true }
        }, LinearLayout.LayoutParams(-1, kit.px(58 * kit.gap)))
    }
    fun hideKeyboard() { kit.ctx.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0); prompt.clearFocus() }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; closing = false }
            MotionEvent.ACTION_MOVE -> if (!closing && y0 > top && x0 < width - kit.px(44) && e.y - y0 > slop && e.y - y0 > abs(e.x - x0) && (list.visibility != VISIBLE || !list.canScrollVertically(-1))) { closing = true; shut() }
        }
        return closing
    }
}
