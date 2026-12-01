package fr.spotmarine.util

import android.graphics.Color

/** Échelles de couleur sobres, inspirées des cartes de vent type Windfinder. */
class ColorScale(private val stops: DoubleArray, private val colors: IntArray) {
    val min get() = stops.first()
    val max get() = stops.last()

    fun color(v: Double, alpha: Int = 255): Int {
        if (v.isNaN()) return Color.TRANSPARENT
        if (v <= stops.first()) return withAlpha(colors.first(), alpha)
        if (v >= stops.last()) return withAlpha(colors.last(), alpha)
        var i = 1
        while (v > stops[i]) i++
        val f = (v - stops[i - 1]) / (stops[i] - stops[i - 1])
        val a = colors[i - 1]; val b = colors[i]
        val ea = Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f
        return Color.argb(
            (alpha * ea / 255).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
        )
    }

    fun ticks(): DoubleArray = stops

    private fun withAlpha(c: Int, a: Int) = Color.argb(a * Color.alpha(c) / 255, Color.red(c), Color.green(c), Color.blue(c))

    companion object {
        private fun c(vararg hex: String) = IntArray(hex.size) { Color.parseColor(hex[it]) }

        val WIND = ColorScale(
            doubleArrayOf(0.0, 5.0, 8.0, 11.0, 14.0, 17.0, 21.0, 25.0, 30.0, 35.0, 42.0, 50.0),
            c("#24345E", "#2A5E9C", "#2C8FB0", "#2FAE8C", "#5CC46A", "#B5D43F", "#E8CF3A",
                "#EEA02E", "#E5612C", "#D23A3A", "#AD2E7C", "#7A3FA8"),
        )
        val WAVE = ColorScale(
            doubleArrayOf(0.0, 0.5, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 7.0),
            c("#1E3560", "#285FA6", "#2C8FB0", "#3FB98A", "#C9D43F", "#EEA02E", "#E5612C", "#D23A3A", "#7A3FA8"),
        )
        val TEMP = ColorScale(
            doubleArrayOf(0.0, 5.0, 10.0, 13.0, 16.0, 19.0, 22.0, 26.0, 30.0),
            c("#3A4FA0", "#2E7DC4", "#2C9FB4", "#3FB98A", "#9ACD45", "#E8CF3A", "#EEA02E", "#E5612C", "#D23A3A"),
        )
        val PRECIP = ColorScale(
            doubleArrayOf(0.0, 0.1, 0.5, 1.0, 2.0, 4.0, 8.0),
            c("#00000000", "#3A6FB8", "#2C8FB0", "#3FB98A", "#C9D43F", "#EEA02E", "#D23A3A"),
        )

        /** Couleur de texte lisible sur un fond donné. */
        fun onColor(bg: Int): Int {
            val l = 0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)
            return if (l > 140) Color.parseColor("#0B0F14") else Color.WHITE
        }
    }
}
