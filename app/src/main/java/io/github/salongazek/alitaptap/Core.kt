package io.github.salongazek.alitaptap

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Plain logic with no Android in it, so it can be tested on the computer. */
object Search {
    /** Best match first: the name starts with it, then a word does, then it's anywhere inside. */
    fun rank(names: List<String>, query: String): List<Int> {
        val q = query.trim().lowercase(); if (q.isEmpty()) return emptyList()
        return names.indices.mapNotNull { i ->
            val n = names[i].lowercase()
            val r = when { n.startsWith(q) -> 0; n.contains(" $q") -> 1; n.contains(q) -> 2; else -> return@mapNotNull null }
            i to r
        }.sortedWith(compareBy({ it.second }, { names[it.first].lowercase() })).map { it.first }
    }
}

/** A note, or a checklist when it has ticks: the numbers of its ticked lines. */
class Note(val text: String, val ticks: Set<Int>? = null) {
    /** The same words as the other kind. */
    fun flipped() = of(text, if (ticks == null) List(text.count { it == '\n' } + 1) { false } else null)
    fun unticked() = of(text, text.split('\n').indices.map { it in ticks.orEmpty() }, false)

    companion object {
        /** Tidied for keeping, or null when nothing is written. A checklist drops its empty lines. */
        fun of(text: String, ticks: List<Boolean>?, keepTicked: Boolean = true): Note? {
            if (ticks == null) return text.trimEnd().trimStart('\n').takeIf { it.isNotBlank() }?.let { Note(it) }
            val l = text.split('\n').mapIndexed { i, s -> s.trim() to ticks.getOrElse(i) { false } }.filter { it.first.isNotEmpty() && (keepTicked || !it.second) }
            return if (l.isEmpty()) null else Note(l.joinToString("\n") { it.first }, l.indices.filter { l[it].second }.toSet())
        }
        /** Keeps each tick with its words while lines are added and removed. The change starts on `line`, takes out `gone` line breaks and puts in `come`;
         * head: nothing stands before it on its line, tail: something stands after it. */
        fun edit(t: List<Boolean>, line: Int, gone: Int, come: Int, head: Boolean, tail: Boolean): List<Boolean> {
            if (gone == 0 && come == 0) return t
            val mid = if (head) List(come) { false } + (tail && t.getOrElse(line + gone) { false }) else listOf(t.getOrElse(line) { false }) + List(come) { false }
            return t.take(line) + mid + t.drop(line + gone + 1)
        }
    }
}

/** Amounts are whole cents, so nothing is lost to rounding. */
/** Where money is kept. start is what was there before the first entry. */
data class Account(val id: Int, val name: String, val start: Long)
/** Money in (+) or out (-) of an account. A transfer has a second account, to, and its cents are always above zero. */
data class Entry(val day: java.time.LocalDate, val cents: Long, val text: String, val acc: Int, val to: Int = 0) {
    /** What it does to one account. */
    fun on(id: Int): Long = (if (acc == id) (if (to != 0) -cents else cents) else 0) + if (to == id) cents else 0
}

object Money {
    fun balance(a: Account, all: List<Entry>): Long = a.start + all.sumOf { it.on(a.id) }
    /** Takes an account and its entries out. The other accounts keep the balance they had. */
    fun without(id: Int, accounts: List<Account>, all: List<Entry>): Pair<List<Account>, List<Entry>> {
        val (gone, left) = all.partition { it.acc == id || it.to == id }
        return accounts.filter { it.id != id }.map { a -> a.copy(start = a.start + gone.sumOf { it.on(a.id) }) } to left
    }
    /** A balance as typed: empty is zero, and it may be below zero. */
    fun signed(s: String): Long? { val t = s.trim(); return if (t.isEmpty() || t.replace(",", "").toBigDecimalOrNull()?.signum() == 0) 0 else if (t.startsWith("-")) parse(t.drop(1))?.let { -it } else parse(t) }
    fun parse(s: String): Long? = s.replace(",", "").trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it < java.math.BigDecimal(1_000_000_000_000L) }?.movePointRight(2)?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()?.takeIf { it > 0 }
    fun show(cents: Long): String { val a = abs(cents); return (if (cents < 0) "-" else "") + String.format(java.util.Locale.US, "%,d", a / 100) + if (a % 100 == 0L) "" else ".%02d".format(java.util.Locale.US, a % 100) }
}

/** The days a month page shows: whole weeks, from the first day of the week. */
fun monthDays(m: java.time.YearMonth, first: java.time.DayOfWeek): List<java.time.LocalDate> {
    val start = m.atDay(1).let { it.minusDays(((it.dayOfWeek.value - first.value + 7) % 7).toLong()) }
    val weeks = (java.time.temporal.ChronoUnit.DAYS.between(start, m.atEndOfMonth()).toInt() + 7) / 7
    return List(weeks * 7) { start.plusDays(it.toLong()) }
}

/** Where each firefly sits. A light keeps its place for as long as its notification waits. */
class Sky(private val gap: Float = 215f) {
    private val spots = LinkedHashMap<String, Pair<Float, Float>>()
    /** Keys oldest first; positions are on a 1080 wide screen, inside LEFT..RIGHT and TOP..BOTTOM. */
    fun place(keys: List<String>): Map<String, Pair<Float, Float>> {
        spots.keys.retainAll(keys.toSet())
        for (k in keys) if (k !in spots) {
            val r = Random(k.hashCode()); var best = 0f to 0f; var far = -1f
            for (t in 0 until 80) {
                val x = LEFT + r.nextFloat() * (RIGHT - LEFT); val y = TOP + r.nextFloat() * (BOTTOM - TOP)
                val d = spots.values.minOfOrNull { hypot(it.first - x, it.second - y) } ?: Float.MAX_VALUE
                if (d > far) { far = d; best = x to y }
                if (d >= gap) break
            }
            spots[k] = best
        }
        return spots.toMap()
    }
    companion object {
        const val LEFT = 170f; const val RIGHT = 910f; const val TOP = 280f; const val BOTTOM = 930f; const val MAX = 14
        /** Newest is the biggest and brightest. */
        fun size(age: Int): Pair<Float, Float> = listOf(92f to 1f, 72f to .95f, 58f to .85f, 46f to .75f, 40f to .65f).getOrElse(age) { 34f to .6f }
    }
}

/** The small readings on the top line. */
object Meter {
    const val BATTERY = 13
    val WIFI = listOf(".33333.", "3.....3", "..222..", ".2...2.", "...1...")
    val BOLT = listOf("..#", ".#.", "###", ".#.", "#..")
    fun percent(level: Int, scale: Int) = if (level < 0 || scale <= 0) -1 else (level * 100f / scale).roundToInt().coerceIn(0, 100)
    fun wifi(rssi: Int) = when { rssi >= -66 -> 3; rssi >= -77 -> 2; else -> 1 }
    /** 13 by 5 dots: 2 is lit, 1 is unlit, 0 is nothing. The shell always shows; any charge at all lights one column. */
    fun battery(x: Int, y: Int, level: Int): Int = when {
        x == BATTERY - 1 -> if (y in 1..3) 2 else 0
        x == 0 || x == BATTERY - 2 || y == 0 || y == 4 -> 2
        x - 1 < (level * 10 / 100f).roundToInt().coerceAtLeast(if (level > 0) 1 else 0) -> 2
        else -> 1
    }
}

/** The big battery, made like the clock's digits: textured patches of dots, strays around them, nothing quite straight. Sizes are in cells of n by n dots. */
class Cell(val cols: Int, val rows: Int, val upright: Boolean, private val n: Int) {
    private val long = if (upright) rows else cols; private val wide = if (upright) cols else rows
    private val tip = 2; private val body = long - tip
    /** The shell, ready for Dots.paint. */
    fun shell() = Array(rows) { y -> FloatArray(cols) { x ->
        val i = if (upright) rows - 1 - y else x; val j = if (upright) x else y; val cap = maxOf(2, wide * 3 / 10)
        val on = if (i >= body) j in cap until wide - cap else (i < 2 || i >= body - 2 || j < 2 || j >= wide - 2) && !((i == 0 || i == body - 1) && (j == 0 || j == wide - 1))
        if (on) 1f else 0f
    } }

    /** The inside, in dots: `along` runs from the foot to the tip. It starts right at the shell, and the texture leaves the gap. */
    val along = (body - 4) * n; val across = (wide - 4) * n
    private val mask = FloatArray(along * across); private val grain = Random(7).let { r -> FloatArray(mask.size) { r.nextFloat() } }
    val light = FloatArray(mask.size)
    /** Drifting dots: along, across and brightness, three numbers each. They don't keep to the grid. */
    val loose: FloatArray
    private class Fly(val lane: Float, val pace: Float, val start: Float, val sway: Float)
    private val flies: List<Fly>
    init {
        val r = Random(5); val cl = along / n; val cw = across / n
        for (ci in 0 until cl) for (cj in 0 until cw) {
            val rim = minOf(ci, cj, minOf(cl - 1 - ci, cw - 1 - cj)); val on = Dots.texture(r, rim <= 1)
            for (a in 0 until n) for (b in 0 until n) mask[(ci * n + a) * across + cj * n + b] = if (rim == 0) (if (r.nextFloat() < .16f) .55f else 0f) else if (on(a, b)) 1f else 0f
        }
        flies = List(across * 3 / 5) { Fly(n + r.nextFloat() * (across - 2 * n), .05f + r.nextFloat() * .09f, r.nextFloat(), r.nextFloat() * 6.28f) }
        loose = FloatArray(flies.size * 3)
    }

    /** Seconds since it appeared, or below zero for a still picture. */
    fun frame(level: Int, t: Float) {
        val still = t < 0; val s = if (still) 0f else t; val grow = if (still) 1f else 1 - (1 - (t / 1.3f).coerceAtMost(1f)).let { it * it * it }
        val part = level.coerceIn(0, 100) / 100f * grow; val full = level >= 100 && grow >= 1f; val front = n + (along - 2 * n) * part
        for (j in 0 until across) {
            val edge = if (full) along + 99f else if (still) front - 3 else front + 2.6f * sin(j * .13f + s * .8f) + 1.8f * sin(j * .31f - s * .55f)
            for (i in 0 until along) {
                val k = i * across + j; val m = mask[k]; if (m == 0f || part == 0f) { light[k] = 0f; continue }
                // Thick below the edge, thinning out above it.
                val p = ((edge - i + 9) / 20f).coerceIn(0f, 1.2f); val here = ((p * p * p - grain[k] * .98f) * 5).coerceIn(0f, 1f)
                val warm = if (still) .5f else .5f + .5f * sin(i * .09f + 1.5f * sin(j * .06f + s * .35f) - s * 1.3f)
                light[k] = here * m * (.66f + .34f * warm)
            }
        }
        flies.forEachIndexed { q, f ->
            val way = (s * f.pace + f.start) % 1f; val end = along - n.toFloat(); val at = end - way * (end - front)
            loose[q * 3] = at; loose[q * 3 + 1] = (f.lane + 2.2f * sin(way * 9 + f.sway)).coerceIn(0f, across - 1f)
            loose[q * 3 + 2] = if (still || full) 0f else (way * 6).coerceAtMost(1f) * ((end - front) / (4f * n)).coerceIn(0f, 1f) * (.45f + .5f * (.5f + .5f * sin(f.sway * 7)))
        }
    }
}

/** A clock digit as square dots: every covered cell gets one of a few textures, strays scatter around the strokes. */
object Dots {
    class Spec(val cols: Int, val rows: Int, val n: Int, val pitch: Int, val dot: Int, val clean: Boolean = false) { val cell get() = n * pitch }
    const val HALO = 2
    private val textures: List<Pair<Int, (Int, Int) -> Boolean>> = listOf(
        6 to { _, _ -> true }, 3 to { i, j -> (i * 3 + j * 2) % 7 != 0 }, 2 to { i, j -> (i + j) % 2 == 0 },
        2 to { i, j -> (i + j) % 3 != 2 }, 1 to { _, j -> j % 2 == 0 }, 1 to { i, _ -> i % 2 == 0 })
    private val edges = textures.drop(2)
    private fun pick(l: List<Pair<Int, (Int, Int) -> Boolean>>, rnd: Random): (Int, Int) -> Boolean { var r = rnd.nextInt(l.sumOf { it.first }); return l.first { r -= it.first; r < 0 }.second }
    fun texture(rnd: Random, edge: Boolean) = pick(if (edge) edges else textures, rnd)

    /** cover[y][x] is how much of each cell the letter fills. Returns alpha 0..255, w * h, with `margin` pixels around for the glow. */
    fun paint(cover: Array<FloatArray>, cols: Int, s: Spec, margin: Int, seed: Int, solid: Boolean): IntArray {
        val w = (cols + 2 * HALO) * s.cell + 2 * margin; val h = (s.rows + 2 * HALO) * s.cell + 2 * margin
        val out = IntArray(w * h); val rnd = Random(seed)
        fun at(x: Int, y: Int) = cover.getOrNull(y - HALO)?.getOrNull(x - HALO) ?: 0f
        fun cell(cx: Int, cy: Int, alpha: Int, on: (Int, Int) -> Boolean) {
            for (j in 0 until s.n) for (i in 0 until s.n) if (on(i, j)) {
                val x = margin + cx * s.cell + i * s.pitch; val y = margin + cy * s.cell + j * s.pitch
                for (b in y until y + s.dot) out.fill(alpha, b * w + x, b * w + x + s.dot)
            }
        }
        fun pick(l: List<Pair<Int, (Int, Int) -> Boolean>>) = pick(l, rnd)
        for (y in 0 until s.rows + 2 * HALO) for (x in 0 until cols + 2 * HALO) {
            val c = at(x, y)
            when {
                s.clean -> if (c >= .4f) cell(x, y, 255) { _, _ -> true }
                c >= .4f && solid -> cell(x, y, 255) { _, _ -> true }
                c >= .75f -> cell(x, y, 255, pick(textures))
                c >= .4f -> cell(x, y, 255, pick(edges))
                c >= .15f -> cell(x, y, 220) { _, _ -> rnd.nextFloat() < .35f }
                else -> {
                    var d = 99
                    for (b in -HALO..HALO) for (a in -HALO..HALO) if (at(x + a, y + b) >= .4f) d = minOf(d, max(abs(a), abs(b)))
                    if (d == 1) cell(x, y, 160) { _, _ -> rnd.nextFloat() < .12f } else if (d == 2) cell(x, y, 120) { _, _ -> rnd.nextFloat() < .04f }
                }
            }
        }
        return out
    }

    /** Dots, a tight glow, a soft bloom, and a wide faint light behind it all. */
    fun glow(a: IntArray, w: Int, h: Int, k: Float): IntArray {
        val tight = blur(a, w, h, 3 * k); val bloom = blur(a, w, h, 8 * k); val wide = blur(a, w, h, 20 * k)
        return IntArray(a.size) { val f = max(a[it], max(tight[it], minOf(255, (bloom[it] * 1.6f).toInt()))); f + (wide[it] * .35f * (255 - f) / 255).toInt() }
    }

    /** Without a glow: a little ink soaks in around the dots, so small digits stay solid. */
    fun soak(a: IntArray, w: Int, h: Int, k: Float): IntArray { val b = blur(a, w, h, 2.2f * k); return IntArray(a.size) { max(a[it], (b[it] * .5f).toInt()) } }

    /** Three box blurs, which is as good as a gaussian here. */
    fun blur(src: IntArray, w: Int, h: Int, sigma: Float): IntArray {
        val r = ((sqrt(4 * sigma * sigma + 1) - 1) / 2).roundToInt().coerceAtLeast(1); var a = src; var b = IntArray(src.size)
        fun run(from: IntArray, to: IntArray, lines: Int, len: Int, step: Int, jump: Int) {
            for (l in 0 until lines) {
                val o = l * jump; var sum = 0
                for (i in 0..minOf(r, len - 1)) sum += from[o + i * step]
                for (i in 0 until len) {
                    to[o + i * step] = sum / (2 * r + 1)
                    if (i + r + 1 < len) sum += from[o + (i + r + 1) * step]
                    if (i - r >= 0) sum -= from[o + (i - r) * step]
                }
            }
        }
        a = src.copyOf()
        repeat(3) { run(a, b, h, w, 1, w); run(b, a, w, h, w, 1) }
        return a
    }
}
