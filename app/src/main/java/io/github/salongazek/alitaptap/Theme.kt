package io.github.salongazek.alitaptap

import android.graphics.Color

/** Every color on screen comes from here. To add a theme, add one entry to ALL. */
class Theme(
    val id: String, val name: String,
    bg: String, main: String, dim: String, muted: String, ink: String, amber: String, red: String,
    digit: String, panel: String, rule: String,
    val glow: Boolean, val light: Boolean,
) {
    val bg = c(bg); val main = c(main); val dim = c(dim); val muted = c(muted); val ink = c(ink)
    val amber = c(amber); val red = c(red); val digit = c(digit); val panel = c(panel); val rule = c(rule)

    companion object {
        private fun c(s: String) = Color.parseColor(s)
        val ALL = listOf(
            Theme("terminal", "Terminal", "#030705", "#69e6a0", "#3f9e5d", "#60806c", "#dff3e6", "#ffc96b", "#ff5f56",
                "#74ffb1", "#07100b", "#733f9e5d", glow = true, light = false),
            Theme("paper", "Paper", "#f3efe6", "#232a24", "#59625a", "#6f6f62", "#000000", "#b3620c", "#b3261e",
                "#232a24", "#faf7f0", "#66232a24", glow = false, light = true),
        )
        fun of(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]
        fun after(t: Theme) = ALL[(ALL.indexOf(t) + 1) % ALL.size]
        fun alpha(color: Int, a: Float) = Color.argb((Color.alpha(color) * a).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    }
}
