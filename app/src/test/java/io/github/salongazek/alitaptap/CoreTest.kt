package io.github.salongazek.alitaptap

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class CoreTest {
    private val names = listOf("Calculator", "Google Calendar", "Camera", "Scanner", "Maps")
    @Test fun startsWithComesFirst() = assertEquals(listOf("Calculator", "Camera", "Google Calendar", "Scanner"), Search.rank(names, " CA").map { names[it] })
    @Test fun emptySearchFindsNothing() = assertTrue(Search.rank(names, "  ").isEmpty())

    @Test fun lightsKeepTheirPlace() {
        val sky = Sky(); val a = sky.place(listOf("a", "b", "c")); val b = sky.place(listOf("b", "c", "d"))
        assertEquals(a["b"], b["b"]); assertEquals(a["c"], b["c"]); assertFalse("a" in b)
    }
    @Test fun lightsStayInsideAndApart() {
        val s = Sky().place(List(6) { "n$it" }).values.toList()
        for ((x, y) in s) { assertTrue(x in Sky.LEFT..Sky.RIGHT); assertTrue(y in Sky.TOP..Sky.BOTTOM) }
        for (i in s.indices) for (j in 0 until i) assertTrue(hypot(s[i].first - s[j].first, s[i].second - s[j].second) > 120)
    }

    @Test fun batteryIconFollowsTheLevel() {
        fun lit(l: Int) = (1..10).count { Meter.battery(it, 2, l) == 2 }
        assertEquals(listOf(0, 1, 5, 10), listOf(0, 1, 50, 100).map(::lit))
    }
    @Test fun bigBatteryFillsWithTheLevel() {
        val c = Cell(34, 58, true, 3); fun sum(l: Int, t: Float = -1f): Float { c.frame(l, t); return c.light.sum() }
        assertTrue(sum(10) < sum(50) && sum(50) < sum(100))
        for (t in 0..400) for (l in listOf(0, 1, 63, 99, 100)) { c.frame(l, t / 10f); assertTrue(c.light.all { it in 0f..1f }); for (q in c.loose.indices step 3) { assertTrue(c.loose[q] in 0f..c.along.toFloat()); assertTrue(c.loose[q + 1] in 0f..c.across.toFloat()); assertTrue(c.loose[q + 2] in 0f..1f) } }
    }

    private val ticks = listOf(true, false, true)
    @Test fun ticksStayWithTheirWords() {
        fun e(line: Int, gone: Int, come: Int, head: Boolean, tail: Boolean) = Note.edit(ticks, line, gone, come, head, tail)
        assertEquals(ticks, e(1, 0, 0, false, true)) // typing
        assertEquals(listOf(true, false, false, true), e(0, 0, 1, false, false)) // Enter after the first line
        assertEquals(listOf(false, true, false, true), e(0, 0, 1, true, true)) // Enter before it
        assertEquals(listOf(true, true), e(1, 1, 0, true, true)) // the second line taken out
        assertEquals(listOf(true, true), e(0, 1, 0, false, true)) // the second line joined to the first
        assertEquals(listOf(false), e(0, 2, 0, true, false)) // all replaced
        assertEquals(listOf(false, false), e(0, 2, 1, true, false))
    }
    @Test fun notesAreTidied() {
        assertNull(Note.of(" \n ", null)); assertNull(Note.of("\n", listOf(true, true)))
        assertEquals("a\n\n b", Note.of("\na\n\n b\n", null)!!.text)
        val c = Note.of("milk\n\n rice \n", listOf(false, true, true, false))!!
        assertEquals("milk\nrice", c.text); assertEquals(setOf(1), c.ticks)
        assertEquals("milk", c.unticked()!!.text); assertNull(c.flipped()!!.ticks); assertEquals(emptySet<Int>(), Note("a\nb").flipped()!!.ticks)
    }

    @Test fun amounts() {
        assertEquals(125050L, Money.parse("1,250.50")); assertEquals(500L, Money.parse(" 5 ")); assertNull(Money.parse("")); assertNull(Money.parse("0")); assertNull(Money.parse(".")); assertNull(Money.parse("-4"))
        assertEquals("1,250.50", Money.show(125050)); assertEquals("-5", Money.show(-500)); assertEquals("-0.05", Money.show(-5)); assertEquals("0", Money.show(0))
    }
    @Test fun accountsAndTransfers() {
        val d = java.time.LocalDate.of(2026, 12, 30); val cash = Account(1, "Cash", 0); val bank = Account(2, "Bank", 100000)
        val all = listOf(Entry(d, 50000, "pay", 1), Entry(d, -2000, "food", 1), Entry(d, 30000, "", 2, 1), Entry(d, 1000, "", 1, 2))
        assertEquals(77000L, Money.balance(cash, all)); assertEquals(71000L, Money.balance(bank, all))
        // A transfer never changes the total.
        assertEquals(100000L + 48000L, Money.balance(cash, all) + Money.balance(bank, all))
        // Deleting an account leaves the other one's balance alone.
        val (a, e) = Money.without(2, listOf(cash, bank), all); assertEquals(1, a.size); assertEquals(2, e.size); assertEquals(77000L, Money.balance(a[0], e))
        assertEquals(0L, Money.signed("")); assertEquals(0L, Money.signed("0")); assertEquals(-550L, Money.signed("-5.50")); assertEquals(125000L, Money.signed("1,250")); assertNull(Money.signed("-")); assertNull(Money.signed("1-2"))
    }
    @Test fun monthsAreWholeWeeks() {
        val sun = java.time.DayOfWeek.SUNDAY; val mon = java.time.DayOfWeek.MONDAY
        for (i in 0L..60L) for (f in listOf(sun, mon)) { val m = java.time.YearMonth.of(2026, 1).plusMonths(i); val d = monthDays(m, f); assertEquals(0, d.size % 7); assertEquals(f, d[0].dayOfWeek); assertTrue(m.atDay(1) in d.take(7)); assertTrue(m.atEndOfMonth() in d.takeLast(7)) }
        assertEquals(28, monthDays(java.time.YearMonth.of(2026, 2), sun).size)
    }

    private val spec = Dots.Spec(4, 5, 3, 6, 4)
    private val bar = Array(5) { FloatArray(4) { x -> if (x == 1) 1f else 0f } }
    @Test fun dotsFillTheStrokeAndNeverSpill() {
        val a = Dots.paint(bar, 4, spec, 0, 1, true); val w = 8 * 18
        assertEquals(w * 9 * 18, a.size)
        assertEquals(255, a[(2 * 18) * w + 3 * 18]); assertEquals(0, a[(2 * 18) * w + 3 * 18 + 4])
    }
    @Test fun sameSeedSameDigit() { assertArrayEquals(Dots.paint(bar, 4, spec, 0, 7, false), Dots.paint(bar, 4, spec, 0, 7, false)); assertFalse(Dots.paint(bar, 4, spec, 0, 7, false).contentEquals(Dots.paint(bar, 4, spec, 0, 8, false))) }
    @Test fun blurKeepsAFlatFieldFlat() { val b = Dots.blur(IntArray(60 * 60) { 200 }, 60, 60, 3f); assertEquals(200, b[30 * 60 + 30]) }
    @Test fun glowNeverPassesFull() { val a = Dots.paint(bar, 4, spec, 44, 1, false); assertTrue(Dots.glow(a, 8 * 18 + 88, 9 * 18 + 88, 1f).all { it in 0..255 }) }
}
