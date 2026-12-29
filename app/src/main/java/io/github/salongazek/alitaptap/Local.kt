package io.github.salongazek.alitaptap

import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

private class Event(val day: LocalDate, val time: String, val text: String)
/** state: 0 to do, 1 in progress, 2 done. */
private class Task(val text: String, val state: Int, val due: LocalDate?)
private class Project(val name: String, val open: Boolean, val tasks: List<Task>)

/** One of Alitaptap's own widgets. It draws itself again whenever its data changes. */
@SuppressLint("ViewConstructor")
class LocalView(m: MainActivity, private val draw: (LocalView) -> Unit) : LinearLayout(m) {
    init { orientation = VERTICAL; val p = m.kit.px(6); setPadding(p, 0, p, 0); fill() }
    fun fill() { removeAllViews(); draw(this) }
}

/** A one-line box to type in. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class Field(private val kit: Kit, value: String, size: Float) : EditText(kit.ctx, null, 0, R.style.Pad) {
    private val p = Paint()
    init { plainLook(kit, size); isSingleLine = true; setPadding(0, kit.px(8), kit.px(18), kit.px(10)); setText(value); imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN; setSelection(length()) }
    override fun onDraw(c: Canvas) { super.onDraw(c); stillCursor(kit, c, p) }
    override fun onSelectionChanged(a: Int, b: Int) { super.onSelectionChanged(a, b); invalidate() }
}

/** A small page for adding or changing one thing. Save keeps it, going back doesn't. */
@SuppressLint("ViewConstructor")
class Form(private val kit: Kit, title: String, top: Int, private val save: () -> Unit) : LinearLayout(kit.ctx) {
    private val body = LinearLayout(kit.ctx).apply { orientation = VERTICAL; setPadding(0, 0, 0, kit.px(20)) }
    private var first: Field? = null; private var last: Field? = null
    init {
        orientation = VERTICAL; setBackgroundColor(kit.th.bg); isClickable = true; setPadding(kit.px(24), top, kit.px(24), 0)
        val head = LinearLayout(kit.ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(kit.text(title, 17f).apply { letterSpacing = .06f }, LayoutParams(0, kit.px(48), 1f))
        head.addView(kit.text("save", 17f).apply { setPadding(kit.px(30), 0, 0, 0); setOnClickListener { save() } }, LayoutParams(-2, kit.px(48)))
        addView(head); addView(kit.rule(), LayoutParams(-1, kit.px(2)))
        addView(PageScroll(kit.ctx).apply { addView(body) }, LayoutParams(-1, 0, 1f))
    }
    fun field(label: String, value: String, size: Float = 21f, number: Boolean = false, minus: Boolean = false): Field {
        body.addView(kit.text(label, 15f, kit.th.muted), LayoutParams(-1, -2).apply { topMargin = kit.px(20) })
        val f = Field(kit, value, size).apply {
            inputType = if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            if (number) keyListener = DigitsKeyListener.getInstance(if (minus) "-0123456789.," else "0123456789.,"); typeface = Kit.medium(context)
            contentDescription = label; setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_NEXT) false else { save(); true } }
        }
        body.addView(f, LayoutParams(-1, -2)); body.addView(kit.rule(), LayoutParams(-1, kit.px(2))); if (first == null) first = f
        last?.let { it.imeOptions = it.imeOptions and EditorInfo.IME_MASK_ACTION.inv() or EditorInfo.IME_ACTION_NEXT }; last = f
        return f
    }
    fun row(label: String, value: String, color: Int = kit.th.main, tap: (TextView) -> Unit): TextView {
        val right = kit.text(value, 18f, kit.th.dim)
        body.addView(LinearLayout(kit.ctx).apply { gravity = Gravity.CENTER_VERTICAL; addView(kit.text(label, 18f, color), LayoutParams(0, -1, 1f)); addView(right, LayoutParams(-2, -1)); setOnClickListener { hideKeyboard(); tap(right) } }, LayoutParams(-1, kit.px(54)).apply { topMargin = kit.px(4) })
        return right
    }
    private fun keys() = kit.ctx.getSystemService(InputMethodManager::class.java)
    fun type() { val f = first ?: return; f.requestFocus(); f.post { keys().showSoftInput(f, 0) } }
    fun inset(bottom: Int) = setPadding(paddingLeft, paddingTop, paddingRight, bottom)
    fun hideKeyboard() { keys().hideSoftInputFromWindow(windowToken, 0) }
}

/** To-do, Calendar, Money and Projects: kept on the phone, never sent anywhere. */
class Locals(private val m: MainActivity) {
    private val kit get() = m.kit; private val th get() = m.kit.th; private val store get() = m.store
    private var month: YearMonth? = null

    fun view(kind: String, id: Int) = LocalView(m) { v -> when (kind) { TODO -> todo(v, id); CALENDAR -> calendar(v); MONEY -> money(v); else -> projects(v) } }
    fun removed(kind: String, id: Int) { if (kind == TODO) store.setLocal("$TODO$id", null) }

    // ---- shared pieces

    private fun head(to: LinearLayout, title: String, vararg right: Triple<String, String, () -> Unit>) {
        val h = LinearLayout(m).apply { gravity = Gravity.CENTER_VERTICAL }
        h.addView(kit.text(title, 17f).apply { letterSpacing = .06f }, LinearLayout.LayoutParams(0, kit.px(44), 1f))
        for ((t, what, tap) in right) h.addView(kit.text(t, 17f, th.muted).apply { gravity = Gravity.CENTER; setPadding(kit.px(16), 0, if (t == right.last().first) 0 else kit.px(16), 0); contentDescription = what; setOnClickListener { tap() } }, LinearLayout.LayoutParams(-2, kit.px(44)))
        to.addView(h); m.rule(to, 0, 8)
    }
    private fun line(to: LinearLayout, left: String, right: String, color: Int = th.main, rightColor: Int = th.muted, tap: () -> Unit) {
        val pad = kit.px(7 * kit.gap)
        to.addView(LinearLayout(m).apply {
            addView(kit.lines(left, color, 17f).apply { setPadding(0, pad, kit.px(12), pad) }, LinearLayout.LayoutParams(0, -2, 1f)); if (right.isNotEmpty()) addView(kit.lines(right, rightColor, 17f).apply { setPadding(0, pad, 0, pad) }, LinearLayout.LayoutParams(-2, -2)); setOnClickListener { tap() }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun button(name: String, tap: () -> Unit) = kit.text(name, 17f).apply {
        gravity = Gravity.CENTER; background = GradientDrawable().apply { setColor(th.panel); cornerRadius = 3 * kit.u; setStroke(kit.px(1), th.rule) }; setOnClickListener { tap() }
    }
    private fun form(title: String, build: (Form) -> () -> Boolean) {
        var keep: () -> Boolean = { true }
        val f = Form(kit, title, maxOf(kit.px(50), m.top + kit.px(2))) { if (keep()) { m.close(); m.refill() } }
        keep = build(f); f.inset(m.bottom); m.push(MainActivity.Over("form", f)); f.type()
    }
    private fun Form.delete(sure: String = "Delete for good", run: () -> Unit) = row("Delete", "", th.red) { v -> m.menu(v, emptyList(), listOf(MainActivity.Item("Keep") {}, MainActivity.Item(sure, th.red) { m.close(); run(); m.refill() })) }
    private fun near(d: LocalDate): String { val now = LocalDate.now(); return when (d) { now -> "Today"; now.plusDays(1) -> "Tomorrow"; now.minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofPattern(if (d > now.minusDays(300) && d < now.plusDays(300)) "MMM d" else "MMM d, yyyy")) } }
    private fun look() = if (th.light) android.R.style.Theme_Material_Light_Dialog else android.R.style.Theme_Material_Dialog
    private fun pick(d: LocalDate, done: (LocalDate) -> Unit) = DatePickerDialog(m, look(), { _, y, mo, day -> done(LocalDate.of(y, mo + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    private fun list(key: String, name: String) = store.local(key).optJSONArray(name).let { a -> List(a?.length() ?: 0) { a!!.getJSONObject(it) } }
    private fun day(o: JSONObject, k: String = "d") = o.optString(k).takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }

    // ---- to-do

    fun holds(id: Int) = store.local("$TODO$id").optString("t").isNotEmpty()
    private fun setTodo(id: Int, change: JSONObject.() -> Unit) = store.setLocal("$TODO$id", store.local("$TODO$id").apply(change))
    private fun todo(v: LocalView, id: Int) {
        val o = store.local("$TODO$id"); val n = Note(o.optString("t"), o.optJSONArray("x")?.let { x -> List(x.length()) { x.getInt(it) }.toSet() }.orEmpty())
        fun put(now: Note?) = setTodo(id) { put("t", now?.text.orEmpty()); put("x", JSONArray(now?.ticks.orEmpty().sorted())) }
        head(v, o.optString("n").ifEmpty { "To-do" }.uppercase())
        v.addView(kit.checklist(n, { at ->
            val more = at == NotesPage.NEW_LINE; val empty = n.text.isEmpty(); val now = store.local("$TODO$id").optJSONArray("x")?.let { x -> List(x.length()) { x.getInt(it) }.toSet() }.orEmpty()
            val e = NoteEditor(kit, Note(if (more && !empty) n.text + "\n" else n.text, now), if (more) n.text.length + 1 else at, maxOf(kit.px(50), m.top + kit.px(2)), { m.close() }) { put(it) }
            e.inset(m.bottom); m.push(MainActivity.Over("note", e) { e.saveNow(); m.refill() })
        }, null) { put(it) })
    }
    fun rename(id: Int) = form("TO-DO") { f -> val name = f.field("name", store.local("$TODO$id").optString("n").ifEmpty { "To-do" }); { setTodo(id) { put("n", name.text.toString().trim()) }; true } }

    // ---- calendar

    private var events: List<Event>
        get() = list(CALENDAR, "e").map { Event(day(it)!!, it.optString("h"), it.getString("t")) }
        set(v) = store.setLocal(CALENDAR, JSONObject().put("e", JSONArray(v.sortedWith(compareBy({ it.day }, { it.time })).map { JSONObject().put("d", "${it.day}").put("h", it.time).put("t", it.text) })))
    private fun clock(t: String) = if (t.isEmpty()) "" else java.time.LocalTime.parse(t).format(DateTimeFormatter.ofPattern(if (store.clock24) "HH:mm" else "h:mm a"))
    private fun calendar(v: LocalView) {
        val now = LocalDate.now(); val shown = month ?: YearMonth.from(now); val all = events; val busy = all.map { it.day }.toSet()
        fun turn(by: Long) { month = shown.plusMonths(by).takeIf { it != YearMonth.from(LocalDate.now()) }; m.refill() }
        head(v, shown.format(DateTimeFormatter.ofPattern("MMMM yyyy")).uppercase(), Triple("<", "Previous month") { turn(-1) }, Triple(">", "Next month") { turn(1) }, Triple("add", "Add an event") { event(if (shown == YearMonth.from(now)) now else shown.atDay(1), null) })
        val days = monthDays(shown, WeekFields.of(Locale.getDefault()).firstDayOfWeek)
        val h = 44 * kit.gap
        (listOf(null) + days.chunked(7)).forEach { week ->
            v.addView(LinearLayout(m).apply { for (d in week ?: days.take(7)) {
                val t = d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()); val on = d == now && week != null
                addView(kit.text(if (week == null) t else "${d.dayOfMonth}", if (week == null) 14f else 16f, if (on) th.bg else if (week == null || YearMonth.from(d) != shown) th.muted else th.main).apply {
                    gravity = Gravity.CENTER
                    if (week != null) {
                        contentDescription = d.format(DateTimeFormatter.ofPattern("MMMM d")) + if (d in busy) ", has events" else ""; setOnClickListener { showDay(d) }
                        if (on) { background = GradientDrawable().apply { setColor(th.main); cornerRadius = 3 * kit.u }; setShadowLayer(0f, 0f, 0f, 0) }
                        if (d in busy) { foreground = GradientDrawable().apply { setColor(if (on) th.bg else th.amber); setSize(kit.px(12), kit.px(3)) }; foregroundGravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
                    }
                }, LinearLayout.LayoutParams(0, kit.px(if (week == null) 28f else h - 4), 1f).apply { setMargins(kit.px(2), kit.px(2), kit.px(2), kit.px(2)) })
            } }, LinearLayout.LayoutParams(-1, -2))
        }
        val next = all.filter { it.day >= now }.take(3); if (next.isNotEmpty()) m.rule(v, 8, 6)
        for (e in next) line(v, e.text, near(e.day) + if (e.time.isEmpty()) "" else " " + clock(e.time)) { showDay(e.day) }
    }
    private fun showDay(d: LocalDate): Unit = m.sheet("day", d.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")).uppercase()) { b ->
        for (e in events.filter { it.day == d }) line(b, e.text, clock(e.time)) { event(d, e) }
        b.addView(kit.plus("Add an event") { event(d, null) }, LinearLayout.LayoutParams(kit.boxWidth(), -2))
    }
    private fun event(on: LocalDate, old: Event?) = form("EVENT") { f ->
        var d = on; var time = old?.time.orEmpty(); fun others() = events.toMutableList().apply { if (old != null) indexOfFirst { it.day == old.day && it.time == old.time && it.text == old.text }.let { if (it >= 0) removeAt(it) } }
        fun again() { if (m.isOpen("day")) showDay(on) }
        val what = f.field("what", old?.text.orEmpty())
        f.row("Date", near(d)) { v -> pick(d) { d = it; v.text = near(d) } }
        f.row("Time", clock(time).ifEmpty { "none" }) { v ->
            fun choose() { val t = if (time.isEmpty()) java.time.LocalTime.of(9, 0) else java.time.LocalTime.parse(time); TimePickerDialog(m, look(), { _, h, mi -> time = "%02d:%02d".format(Locale.US, h, mi); v.text = clock(time) }, t.hour, t.minute, store.clock24).show() }
            if (time.isEmpty()) choose() else m.menu(v, emptyList(), listOf(MainActivity.Item("Change time") { choose() }, MainActivity.Item("No time") { time = ""; v.text = "none" }))
        }
        if (old != null) f.delete { events = others(); again() }
        ;{ val t = what.text.toString().trim(); if (t.isEmpty()) false else { events = others() + Event(d, time, t); again(); true } }
    }

    // ---- money

    private val accounts: List<Account> get() = list(MONEY, "a").map { Account(it.getInt("i"), it.getString("n"), it.optLong("s")) }.ifEmpty { listOf(Account(1, "Cash", 0)) }
    private val entries: List<Entry> get() = accounts[0].id.let { first -> list(MONEY, "e").map { Entry(day(it)!!, it.getLong("a"), it.optString("t"), it.optInt("c", first), it.optInt("x")) } }
    private fun keep(a: List<Account> = accounts, e: List<Entry> = entries, last: Int = store.local(MONEY).optInt("l")) = store.setLocal(MONEY, JSONObject().put("l", last)
        .put("a", JSONArray(a.map { JSONObject().put("i", it.id).put("n", it.name).put("s", it.start) }))
        .put("e", JSONArray(e.sortedByDescending { it.day }.map { JSONObject().put("d", "${it.day}").put("a", it.cents).put("t", it.text).put("c", it.acc).put("x", it.to) })))
    private fun name(id: Int) = accounts.firstOrNull { it.id == id }?.name.orEmpty()
    private fun last() = store.local(MONEY).optInt("l").let { l -> accounts.firstOrNull { it.id == l } ?: accounts[0] }.id
    /** The account whose page is open, or 0 for all of them. */
    private var viewing = 0
    private fun again() { if (m.isOpen("money")) showMoney(viewing) }

    private fun pair(name: String, cents: Long, size: Float) = LinearLayout(m).apply { orientation = LinearLayout.VERTICAL; addView(kit.text(name, 15f, th.muted)); addView(kit.text(Money.show(cents), size).apply { setPadding(0, kit.px(5), 0, 0) }) }
    private fun money(v: LocalView) {
        val all = entries; val acc = accounts; val now = YearMonth.now(); val here = all.filter { YearMonth.from(it.day) == now && it.to == 0 }
        if (all.isEmpty()) head(v, "MONEY") else head(v, "MONEY", Triple("all", "All entries") { showMoney(0) })
        v.addView(pair("Balance", acc.sumOf { Money.balance(it, all) }, 32f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(6) })
        v.addView(LinearLayout(m).apply {
            addView(pair("In this month", here.filter { it.cents > 0 }.sumOf { it.cents }, 19f), LinearLayout.LayoutParams(0, -2, 1f)); addView(pair("Out this month", -here.filter { it.cents < 0 }.sumOf { it.cents }, 19f), LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(16) })
        val buttons = listOfNotNull(button("+ Income") { entry(true, null) }, button("- Expense") { entry(false, null) }, if (acc.size > 1) button("Transfer") { transfer(null) } else null)
        v.addView(LinearLayout(m).apply { buttons.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, kit.px(50), 1f).apply { if (i > 0) leftMargin = kit.px(8) }) } }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(18); bottomMargin = kit.px(8) })
        v.addView(LinearLayout(m).apply {
            gravity = Gravity.CENTER_VERTICAL; addView(kit.text("Accounts", 15f, th.muted), LinearLayout.LayoutParams(0, -1, 1f))
            addView(kit.text("add", 17f, th.muted).apply { gravity = Gravity.CENTER; setPadding(kit.px(24), 0, 0, 0); contentDescription = "Add an account"; setOnClickListener { account(null) } }, LinearLayout.LayoutParams(-2, -1))
        }, LinearLayout.LayoutParams(-1, kit.px(44)))
        for (a in acc) Money.balance(a, all).let { b -> line(v, a.name, Money.show(b), th.main, if (b < 0) th.red else th.main) { showMoney(a.id) } }
        if (all.isNotEmpty()) m.rule(v, 8, 4)
        for (e in all.take(4)) entryLine(v, e, 0)
    }
    /** seen: the account it is listed under, or 0. */
    private fun entryLine(to: LinearLayout, e: Entry, seen: Int) {
        if (e.to != 0) {
            val way = when (seen) { 0 -> "${name(e.acc)} > ${name(e.to)}"; e.acc -> "To ${name(e.to)}"; else -> "From ${name(e.acc)}" }; val c = if (seen == 0) e.cents else e.on(seen)
            line(to, way + if (e.text.isEmpty()) "" else ", ${e.text}", (if (seen != 0 && c > 0) "+" else "") + Money.show(c), th.main, th.muted) { transfer(e) }
        } else line(to, e.text.ifEmpty { if (e.cents > 0) "Income" else "Expense" }, (if (e.cents > 0) "+" else "") + Money.show(e.cents), th.main, if (e.cents > 0) th.main else th.amber) { entry(e.cents > 0, e) }
    }
    private fun showMoney(id: Int) {
        viewing = id; val a = accounts.firstOrNull { it.id == id }
        m.sheet("money", a?.name?.uppercase() ?: "MONEY") { b ->
            if (a != null) b.addView(LinearLayout(m).apply {
                gravity = Gravity.BOTTOM; addView(pair("Balance", Money.balance(a, entries), 26f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(kit.text("edit", 17f, th.muted).apply { setPadding(kit.px(30), kit.px(14), 0, kit.px(4)); contentDescription = "Edit ${a.name}"; setOnClickListener { account(a) } })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(8) })
            entries.filter { a == null || it.acc == id || it.to == id }.groupBy { YearMonth.from(it.day) }.toSortedMap(reverseOrder()).forEach { (mo, l) ->
                val sum = l.sumOf { if (a != null) it.on(id) else if (it.to != 0) 0 else it.cents }
                b.addView(LinearLayout(m).apply { addView(kit.text(mo.format(DateTimeFormatter.ofPattern("MMMM yyyy")), 17f, th.muted), LinearLayout.LayoutParams(0, -2, 1f)); addView(kit.text(Money.show(sum), 17f, th.muted)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(20) }); m.rule(b, 8, 4)
                l.groupBy { it.day }.forEach { (d, es) -> b.addView(kit.text(near(d), 14f, th.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = kit.px(8) }); es.forEach { entryLine(b, it, id) } }
            }
        }
    }
    private fun Form.account(label: String, now: () -> Int, set: (Int) -> Unit) = row(label, name(now())) { v -> m.menu(v, emptyList(), accounts.map { a -> MainActivity.Item(a.name) { set(a.id); v.text = a.name } }) }
    private fun entry(income: Boolean, old: Entry?) = form(if (income) "INCOME" else "EXPENSE") { f ->
        var d = old?.day ?: LocalDate.now(); var acc = old?.acc ?: last(); fun others() = if (old == null) entries else entries - old
        val much = f.field("amount", old?.let { Money.show(kotlin.math.abs(it.cents)) }.orEmpty(), 30f, true); val what = f.field(if (income) "from" else "for", old?.text.orEmpty())
        if (accounts.size > 1) f.account("Account", { acc }) { acc = it }
        f.row("Date", near(d)) { v -> pick(d) { d = it; v.text = near(d) } }
        if (old != null) f.delete { keep(e = others()); again() }
        ;{ val c = Money.parse(much.text.toString()); if (c == null) false else { keep(e = listOf(Entry(d, if (income) c else -c, what.text.toString().trim(), acc)) + others(), last = acc); again(); true } }
    }
    private fun transfer(old: Entry?) = form("TRANSFER") { f ->
        var d = old?.day ?: LocalDate.now(); var from = old?.acc ?: last(); var to = old?.to ?: accounts.first { it.id != from }.id; fun others() = if (old == null) entries else entries - old
        val much = f.field("amount", old?.let { Money.show(it.cents) }.orEmpty(), 30f, true)
        lateinit var a: TextView; lateinit var b: TextView
        // Picking the account that is on the other side swaps the two.
        fun set(x: Int, first: Boolean) { val was = if (first) from else to; if (first) { if (x == to) to = was; from = x } else { if (x == from) from = was; to = x }; a.text = name(from); b.text = name(to) }
        fun choose(v: View, first: Boolean) = m.menu(v, emptyList(), accounts.map { x -> MainActivity.Item(x.name) { set(x.id, first) } })
        a = f.row("From", name(from)) { choose(it, true) }; b = f.row("To", name(to)) { choose(it, false) }
        f.row("Date", near(d)) { v -> pick(d) { d = it; v.text = near(d) } }
        val what = f.field("note", old?.text.orEmpty())
        if (old != null) f.delete { keep(e = others()); again() }
        ;{ val c = Money.parse(much.text.toString()); if (c == null) false else { keep(e = listOf(Entry(d, c, what.text.toString().trim(), from, to)) + others()); again(); true } }
    }
    private fun account(old: Account?) = form("ACCOUNT") { f ->
        val was = old?.let { Money.balance(it, entries) } ?: 0L
        val name = f.field("name", old?.name.orEmpty()); val much = f.field("balance", if (old == null) "" else Money.show(was), 30f, true, true)
        if (old != null && accounts.size > 1) f.delete("Delete with its entries") { Money.without(old.id, accounts, entries).let { (a, e) -> keep(a, e) }; m.close() }
        ;{
            val n = name.text.toString().trim(); val c = Money.signed(much.text.toString()); val all = accounts
            if (n.isEmpty() || c == null) false else { keep(if (old == null) all + Account(all.maxOf { it.id } + 1, n, c) else all.map { if (it.id == old.id) it.copy(name = n, start = it.start + c - was) else it }); again(); true }
        }
    }

    // ---- projects

    private var projects: List<Project>
        get() = list(PROJECTS, "p").map { p -> val t = p.getJSONArray("t"); Project(p.getString("n"), p.optBoolean("o"), List(t.length()) { t.getJSONObject(it).run { Task(getString("t"), getInt("s"), day(this)) } }) }
        set(v) = store.setLocal(PROJECTS, JSONObject().put("p", JSONArray(v.map { p -> JSONObject().put("n", p.name).put("o", p.open).put("t", JSONArray(p.tasks.map { JSONObject().put("t", it.text).put("s", it.state).put("d", it.due?.toString().orEmpty()) })) })))
    private fun swap(i: Int, p: Project?) { projects = projects.toMutableList().apply { if (p == null) removeAt(i) else set(i, p) } }
    private fun setTask(i: Int, k: Int, t: Task?) { val p = projects[i]; swap(i, Project(p.name, true, p.tasks.toMutableList().apply { if (k < 0) add(t!!) else if (t == null) removeAt(k) else set(k, t) })) }
    private fun projects(v: LocalView) {
        head(v, "PROJECTS", Triple("add", "New project") { project(-1) }); val now = LocalDate.now(); val pad = kit.px(6 * kit.gap)
        projects.forEachIndexed { i, p ->
            val left = p.tasks.count { it.state < 2 }
            v.addView(LinearLayout(m).apply {
                gravity = Gravity.CENTER_VERTICAL; addView(kit.text(p.name, 19f), LinearLayout.LayoutParams(0, -1, 1f)); addView(kit.text(if (p.tasks.isEmpty()) "empty" else if (left == 0) "done" else "$left left", 16f, th.muted)); contentDescription = p.name
                setOnClickListener { swap(i, Project(p.name, !p.open, p.tasks)); m.refill() }
            }, LinearLayout.LayoutParams(-1, kit.px(50 * kit.gap)))
            if (!p.open) return@forEachIndexed
            // In progress first, done last.
            for (k in p.tasks.indices.sortedBy { listOf(1, 0, 2)[p.tasks[it].state] }) {
                val t = p.tasks[k]; val c = if (t.state == 2) th.muted else th.main
                v.addView(LinearLayout(m).apply {
                    addView(kit.lines(if (t.state == 1) "[-]" else box(t.state == 2), if (t.state == 1) th.amber else c).apply { gravity = Gravity.TOP; setPadding(0, pad, 0, pad); contentDescription = (if (t.state == 2) "Untick " else "Tick ") + t.text; setOnClickListener { setTask(i, k, Task(t.text, if (t.state == 2) 0 else 2, t.due)); m.refill() } }, LinearLayout.LayoutParams(kit.boxWidth(), -1))
                    addView(kit.lines(t.text, c).apply { setPadding(0, pad, kit.px(10), pad); setOnClickListener { task(i, k) } }, LinearLayout.LayoutParams(0, -2, 1f))
                    if (t.due != null && t.state < 2) addView(kit.lines(near(t.due), if (t.due < now) th.red else if (t.due == now) th.amber else th.muted, 15f).apply { setPadding(0, pad, 0, pad) }, LinearLayout.LayoutParams(-2, -2))
                }, LinearLayout.LayoutParams(-1, -2))
            }
            v.addView(LinearLayout(m).apply { addView(kit.plus("Add a task to ${p.name}") { task(i, -1) }, LinearLayout.LayoutParams(kit.boxWidth(), -2)); addView(View(m), LinearLayout.LayoutParams(0, 1, 1f)); addView(kit.lines("edit", th.muted, 16f).apply { setPadding(kit.px(24), pad, 0, pad); contentDescription = "Edit ${p.name}"; setOnClickListener { project(i) } }) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = kit.px(10) })
        }
        if (projects.isEmpty()) v.addView(button("New project") { project(-1) }, LinearLayout.LayoutParams(-1, kit.px(50)).apply { topMargin = kit.px(8) })
    }
    private fun project(i: Int) = form("PROJECT") { f ->
        val p = projects.getOrNull(i); val name = f.field("name", p?.name.orEmpty())
        if (p != null) { if (p.tasks.any { it.state == 2 }) f.row("Remove done tasks", "") { swap(i, Project(p.name, true, p.tasks.filter { it.state < 2 })); m.close(); m.refill() }; f.delete { swap(i, null) } }
        ;{ val t = name.text.toString().trim(); if (t.isEmpty()) false else { if (p == null) projects = projects + Project(t, true, emptyList()) else swap(i, Project(t, p.open, p.tasks)); true } }
    }
    private fun task(i: Int, k: Int) = form("TASK") { f ->
        val old = projects[i].tasks.getOrNull(k); var state = old?.state ?: 0; var due = old?.due; val names = listOf("To do", "In progress", "Done"); val what = f.field("task", old?.text.orEmpty())
        f.row("Status", names[state]) { v -> m.menu(v, emptyList(), names.mapIndexed { s, n -> MainActivity.Item(n) { state = s; v.text = n } }) }
        f.row("Due", due?.let(::near) ?: "none") { v ->
            fun put(d: LocalDate?) { due = d; v.text = d?.let(::near) ?: "none" }; val now = LocalDate.now()
            m.menu(v, emptyList(), listOfNotNull(MainActivity.Item("Today") { put(now) }, MainActivity.Item("Tomorrow") { put(now.plusDays(1)) }, MainActivity.Item("Pick a date") { pick(due ?: now) { put(it) } }, if (due != null) MainActivity.Item("None") { put(null) } else null))
        }
        if (old != null) f.delete { setTask(i, k, null) }
        ;{ val t = what.text.toString().trim(); if (t.isEmpty()) false else { setTask(i, k, Task(t, state, due)); true } }
    }

    companion object {
        const val TODO = "todo"; const val CALENDAR = "calendar"; const val MONEY = "money"; const val PROJECTS = "projects"
        val ALL = listOf(TODO to "To-do", CALENDAR to "Calendar", MONEY to "Money", PROJECTS to "Projects")
    }
}
