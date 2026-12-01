package fr.spotmarine.ui.map

import fr.spotmarine.util.Units
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import fr.spotmarine.util.ColorScale
import fr.spotmarine.util.Fmt

/** Barre de légende : chaque palier de l'échelle est un segment égal, valeur affichée dessous. */
class LegendView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var scale: ColorScale = ColorScale.WIND
    private var unit = "kts"
    private val bar = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(ctx, fr.spotmarine.R.color.on_surface_variant); textSize = 10f * d; textAlign = Paint.Align.CENTER
    }

    /** Conversion d'affichage des paliers (ex. vent en km/h) ; null = valeurs telles quelles. */
    private var convert: ((Double) -> String)? = null

    fun set(scale: ColorScale, unit: String, convert: ((Double) -> String)? = null) {
        this.scale = scale; this.unit = unit; this.convert = convert; invalidate()
    }

    override fun onDraw(c: Canvas) {
        val ticks = scale.ticks()
        val barW = 10 * d
        val barX = width - barW - 6 * d
        val top = 20 * d                 // place pour l'unité
        val bottom = height - 8 * d
        val seg = (bottom - top) / ticks.size
        text.textAlign = Paint.Align.RIGHT
        // Écran court : un palier sur deux (ou trois) pour que les chiffres ne se chevauchent pas
        val every = kotlin.math.ceil(12 * d / seg).toInt().coerceAtLeast(1)
        for (i in ticks.indices) {
            val v0 = ticks[i]
            val v1 = if (i + 1 < ticks.size) ticks[i + 1] else ticks[i]
            val yLow = bottom - i * seg // bas du segment du palier i
            // dégradé en 6 sous-segments, du bas (valeur faible) vers le haut
            for (k in 0 until 6) {
                bar.color = scale.color(v0 + (v1 - v0) * k / 6.0)
                if (Color.alpha(bar.color) == 0) bar.color = androidx.core.content.ContextCompat.getColor(context, fr.spotmarine.R.color.outline_variant)
                c.drawRect(barX, yLow - (k + 1) * seg / 6 - 1, barX + barW, yLow - k * seg / 6, bar)
            }
            val label = convert?.invoke(v0) ?: if (v0 < 1 && v0 > 0) Fmt.one(v0) else if (v0 % 1.0 == 0.0) Fmt.int(v0) else Fmt.one(v0)
            if ((ticks.size - 1 - i) % every == 0) c.drawText(label, barX - 4 * d, yLow + 3.5f * d, text)
        }
        text.textAlign = Paint.Align.CENTER
        c.drawText(unit, width / 2f, 13 * d, text)
    }
}
