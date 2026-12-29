package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

private const val SIZE = 18f
private const val SPACING = 1.3f
fun box(on: Boolean) = if (on) "[x]" else "[ ]"
/** Room for a box and one space. */
fun Kit.boxWidth() = (type(SIZE) * .6f * 4).toInt()

fun Kit.lines(s: CharSequence, color: Int, size: Float = SIZE) = text("", size, color).apply { isSingleLine = false; setLineSpacing(0f, SPACING); text = s }
fun Kit.glowing(t: TextView, on: Boolean, color: Int) { t.setTextColor(color); t.setShadowLayer(if (th.glow && on) 7 * u else 0f, 0f, 0f, Theme.alpha(th.main, .28f)) }

/** Lines to tick off. open gets where in the text to put the cursor, or NEW_LINE. */
fun Kit.checklist(n: Note, open: (Int) -> Unit, hold: (() -> Unit)?, changed: (Note) -> Unit) = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL; val pad = px(6 * gap); var now = n; var end = 0
    if (n.text.isNotEmpty()) n.text.split('\n').forEachIndexed { k, item ->
        end += item.length; val at = end; end++
        val mark = lines("", th.main); val name = lines(item, th.main)
        fun show() {
            val on = k in now.ticks!!
            for (t in listOf(mark, name)) glowing(t, !on, if (on) th.muted else th.main)
            mark.text = box(on); mark.contentDescription = (if (on) "Untick " else "Tick ") + item
        }
        show()
        for (t in listOf(mark, name)) { t.gravity = Gravity.TOP; t.setPadding(0, pad, 0, pad); if (hold != null) t.setOnLongClickListener { hold(); true } }
        mark.setOnClickListener { val old = now.ticks!!; now = Note(now.text, if (k in old) old - k else old + k); show(); changed(now) }
        name.setOnClickListener { open(at) }
        addView(LinearLayout(ctx).apply { addView(mark, LinearLayout.LayoutParams(boxWidth(), -1)); addView(name, LinearLayout.LayoutParams(0, -2, 1f)) }, LinearLayout.LayoutParams(-1, -2))
    }
    addView(plus("Add to this checklist") { open(NotesPage.NEW_LINE) }, LinearLayout.LayoutParams(boxWidth(), -2))
}
fun Kit.plus(what: String, tap: () -> Unit) = lines("[+]", th.muted).apply { val pad = px(6 * gap); setPadding(0, pad, 0, pad); contentDescription = what; setOnClickListener { tap() } }

/** What Pad and Field share: Android's blinking cursor is invisible (style Pad), and a still one is drawn. */
fun EditText.plainLook(kit: Kit, size: Float) {
    background = null; includeFontPadding = false; typeface = Kit.medium(context); setTextColor(kit.th.main); setTextSize(0, kit.type(size)); highlightColor = Theme.alpha(kit.th.main, .3f); importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    if (Build.VERSION.SDK_INT >= 29) { textSelectHandle?.mutate()?.let { it.setTint(kit.th.main); setTextSelectHandle(it) }; textSelectHandleLeft?.mutate()?.let { it.setTint(kit.th.main); setTextSelectHandleLeft(it) }; textSelectHandleRight?.mutate()?.let { it.setTint(kit.th.main); setTextSelectHandleRight(it) } }
}
/** A block after the last letter of a line, a bar between letters. */
fun EditText.stillCursor(kit: Kit, c: Canvas, p: Paint) {
    val l = layout ?: return; if (!isFocused || selectionStart != selectionEnd || selectionEnd < 0) return
    val at = selectionEnd; val line = l.getLineForOffset(at); val base = totalPaddingTop + l.getLineBaseline(line).toFloat(); val end = at == length() || text[at] == '\n'; val x = totalPaddingLeft + l.getPrimaryHorizontal(at)
    p.color = kit.th.main; c.drawRect(x + if (end) kit.u * 2 else 0f, base - textSize * .82f, x + if (end) kit.u * 2 + textSize * .5f else kit.u * 2, base + textSize * .2f, p)
}

/** A page of notes: newest on top, and the way to a new one always at the bottom, near the thumb. */
@SuppressLint("ViewConstructor")
class NotesPage(private val kit: Kit, val notes: List<Note>, top: Int, foot: Int, private val open: (Int, Int) -> Unit, private val hold: (Int, View, List<View>) -> Unit, private val changed: (List<Note>) -> Unit, private val fresh: (Boolean) -> Unit) : FrameLayout(kit.ctx) {
    val scroll = PageScroll(kit.ctx); private val now = notes.toMutableList(); private val blocks = ArrayList<View>()
    init {
        val body = LinearLayout(kit.ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(kit.px(24), top, kit.px(24), kit.px(16)) }
        notes.forEachIndexed { i, n ->
            if (i > 0) body.addView(kit.rule(), LinearLayout.LayoutParams(-1, kit.px(2)))
            val v = if (n.ticks == null) plain(i, n) else checks(i, n)
            v.setPadding(0, kit.px(14), 0, kit.px(14)); v.setOnLongClickListener { hold(i, v, blocks); true }
            blocks += v; body.addView(v, LinearLayout.LayoutParams(-1, -2))
        }
        scroll.addView(body); addView(scroll, kit.at(-1, -1, b = foot + kit.px(54)))
        val line = LinearLayout(kit.ctx).apply { setPadding(kit.px(24), 0, kit.px(24), 0) }
        for (list in listOf(false, true)) line.addView(kit.text(if (list) "checklist" else "note", 17f, kit.th.muted, 54f).apply { setPadding(0, 0, kit.px(34), 0); contentDescription = if (list) "New checklist" else "New note"; setOnClickListener { fresh(list) } }, LinearLayout.LayoutParams(-2, kit.px(54)))
        addView(line, kit.at(-1, -2, Gravity.BOTTOM, b = foot))
    }
    private fun plain(i: Int, n: Note) = kit.lines(SpannableString(n.text).apply { val e = n.text.indexOf('\n'); if (e >= 0) setSpan(ForegroundColorSpan(kit.th.dim), e, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }, kit.th.main).apply {
        maxLines = 8; setOnClickListener { open(i, -1) }
    }
    private fun checks(i: Int, n: Note) = kit.checklist(n, { open(i, it) }, { hold(i, blocks[i], blocks) }) { now[i] = it; changed(now.toList()) }
    companion object { const val NEW_LINE = -2 }
}

/** Where a note is typed. In a checklist every line has a box in front of it. */
@SuppressLint("ViewConstructor", "AppCompatCustomView", "ClickableViewAccessibility")
class Pad(private val kit: Kit, note: Note, private val edited: () -> Unit) : EditText(kit.ctx, null, 0, R.style.Pad) {
    private var ticks: List<Boolean>? = note.ticks?.let { t -> List(note.text.count { it == '\n' } + 1) { it in t } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val slop = ViewConfiguration.get(kit.ctx).scaledTouchSlop
    private val left = if (ticks == null) 0 else kit.boxWidth(); private var boxAt = -1; private var y0 = 0f
    init {
        plainLook(kit, SIZE); setLineSpacing(0f, if (ticks == null) SPACING else 1.45f)
        gravity = Gravity.TOP; setPadding(left, kit.px(8), kit.px(12), kit.px(24))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        contentDescription = if (ticks == null) "Note" else "Checklist"
        setText(note.text); dim()
        addTextChangedListener(object : TextWatcher {
            private var line = 0; private var gone = 0; private var head = false; private var tail = false
            override fun beforeTextChanged(s: CharSequence, at: Int, count: Int, after: Int) {
                line = breaks(s, 0, at); gone = breaks(s, at, at + count); head = at == 0 || s[at - 1] == '\n'; tail = at + count < s.length && s[at + count] != '\n'
            }
            override fun onTextChanged(s: CharSequence, at: Int, before: Int, count: Int) { ticks = ticks?.let { Note.edit(it, line, gone, breaks(s, at, at + count), head, tail) } }
            override fun afterTextChanged(s: Editable) { dim(); edited() }
        })
    }
    private fun breaks(s: CharSequence, a: Int, b: Int) = (a until b).count { s[it] == '\n' }
    fun note() = Note.of(text.toString(), ticks)

    /** Ticked lines go quiet. */
    private fun dim() {
        val t = text; t.getSpans(0, t.length, ForegroundColorSpan::class.java).forEach { t.removeSpan(it) }; var at = 0
        ticks?.let { l -> t.toString().split('\n').forEachIndexed { i, s -> if (l.getOrElse(i) { false } && s.isNotEmpty()) t.setSpan(ForegroundColorSpan(kit.th.muted), at, at + s.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); at += s.length + 1 } }
        invalidate()
    }
    override fun onTextContextMenuItem(id: Int) = super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = layout ?: return super.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            y0 = e.y; val y = (e.y - totalPaddingTop).toInt()
            boxAt = if (ticks != null && e.x < left && y < l.height) breaks(text, 0, l.getLineStart(l.getLineForVertical(y))) else -1
            if (boxAt >= 0) return true
        }
        if (boxAt >= 0) {
            if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.y - y0) < slop) { val k = boxAt; ticks = ticks?.mapIndexed { i, on -> if (i == k) !on else on }; dim(); edited() }
            return true
        }
        val below = e.actionMasked == MotionEvent.ACTION_UP && abs(e.y - y0) < slop && e.eventTime - e.downTime < ViewConfiguration.getLongPressTimeout() && e.y - totalPaddingTop > l.height
        return super.onTouchEvent(e).also { if (below) setSelection(length()) }
    }
    override fun onDraw(c: Canvas) {
        super.onDraw(c); val l = layout ?: return; val top = totalPaddingTop.toFloat()
        ticks?.let { t ->
            p.typeface = typeface; p.textSize = textSize; var k = 0
            for (i in 0 until l.lineCount) if (i == 0 || text[l.getLineStart(i) - 1] == '\n') { val on = t.getOrElse(k++) { false }; p.color = if (on) kit.th.muted else kit.th.main; c.drawText(box(on), 0f, top + l.getLineBaseline(i), p) }
        }
        stillCursor(kit, c, p)
    }
    override fun onSelectionChanged(a: Int, b: Int) { super.onSelectionChanged(a, b); invalidate() }
}

/** A note opened over its page. at: where the cursor goes, or below zero to only read. */
@SuppressLint("ViewConstructor")
class NoteEditor(private val kit: Kit, note: Note, at: Int, top: Int, done: () -> Unit, private val save: (Note?) -> Unit) : LinearLayout(kit.ctx) {
    private val later = Runnable { save(pad.note()) }
    private val pad: Pad = Pad(kit, note) { removeCallbacks(later); postDelayed(later, 400) }
    private val scroll = PageScroll(kit.ctx).apply { isFillViewport = true; addView(pad, FrameLayout.LayoutParams(-1, -2)) }
    init {
        orientation = VERTICAL; setBackgroundColor(kit.th.bg); isClickable = true
        val head = LinearLayout(kit.ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(kit.text(if (note.ticks == null) "NOTE" else "CHECKLIST", 17f).apply { letterSpacing = .06f }, LayoutParams(0, kit.px(48), 1f))
        head.addView(kit.text("done", 17f, kit.th.muted).apply { setPadding(kit.px(30), 0, 0, 0); setOnClickListener { done() } }, LayoutParams(-2, kit.px(48)))
        setPadding(kit.px(24), top, kit.px(24), 0); addView(head); addView(kit.rule(), LayoutParams(-1, kit.px(2)).apply { bottomMargin = kit.px(6) }); addView(scroll, LayoutParams(-1, 0, 1f))
        if (at >= 0) { pad.setSelection(at.coerceAtMost(pad.length())); pad.requestFocus(); pad.post { keys().showSoftInput(pad, 0) } }
    }
    private fun keys() = kit.ctx.getSystemService(InputMethodManager::class.java)
    fun inset(bottom: Int) { setPadding(paddingLeft, paddingTop, paddingRight, bottom); scroll.post { if (pad.isFocused) pad.bringPointIntoView(pad.selectionEnd) } }
    fun saveNow() { removeCallbacks(later); save(pad.note()) }
    fun hideKeyboard() { keys().hideSoftInputFromWindow(windowToken, 0); pad.clearFocus() }
}
