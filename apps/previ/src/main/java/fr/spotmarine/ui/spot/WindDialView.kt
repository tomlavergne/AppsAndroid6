package fr.spotmarine.ui.spot

import fr.spotmarine.util.Units
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import fr.spotmarine.R
import fr.spotmarine.util.ColorScale
import fr.spotmarine.util.Fmt
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Cadran anémomètre : rose graduée, secteur « mer », flèche d'origine du vent, vitesse au centre. */
class WindDialView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var wind = Double.NaN
    private var gust = Double.NaN
    private var dir = Double.NaN
    private var facing = -1

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.surface_high) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = ContextCompat.getColor(ctx, R.color.outline)
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.2f * d; color = ContextCompat.getColor(ctx, R.color.muted) }
    private val sea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5f * d; strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(ctx, R.color.primary); alpha = 110
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.on_surface_variant); textSize = 12f * d
        textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.on_surface_variant); textAlign = Paint.Align.CENTER; textSize = 12f * d
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()

    fun setData(wind: Double, gust: Double, dir: Double, facing: Int) {
        this.wind = wind; this.gust = gust; this.dir = dir; this.facing = facing
        contentDescription = "Vent ${Units.w(wind)}, rafales ${Units.w(gust)}"
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 8 * d
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, ring)

        if (facing >= 0) {
            oval.set(cx - r, cy - r, cx + r, cy + r)
            c.drawArc(oval, facing - 90f - 75f, 150f, false, sea)
        }
        for (k in 0 until 16) {
            val a = Math.toRadians(k * 22.5 - 90)
            val inner = if (k % 4 == 0) r - 10 * d else r - 5 * d
            c.drawLine(cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                cx + (cos(a) * r).toFloat(), cy + (sin(a) * r).toFloat(), tick)
        }
        val names = arrayOf("N", "E", "S", "O")
        for (k in 0 until 4) {
            val a = Math.toRadians(k * 90.0 - 90)
            val rr = r - 20 * d
            c.drawText(names[k], cx + (cos(a) * rr).toFloat(), cy + (sin(a) * rr).toFloat() + 4 * d, label)
        }

        if (!dir.isNaN()) {
            // Flèche posée sur le bord, côté d'où vient le vent, pointant vers le centre.
            val col = ColorScale.WIND.color(wind)
            arrow.color = col
            c.save()
            c.rotate(dir.toFloat(), cx, cy)
            path.reset()
            val tip = cy - r + 26 * d
            path.moveTo(cx, tip)
            path.lineTo(cx - 11 * d, tip - 22 * d)
            path.lineTo(cx, tip - 16 * d)
            path.lineTo(cx + 11 * d, tip - 22 * d)
            path.close()
            c.drawPath(path, arrow)
            c.restore()
        }

        if (wind.isNaN() && gust.isNaN()) return // aperçu d'orientation seulement
        big.textSize = r * 0.5f
        big.color = ContextCompat.getColor(context, if (wind.isNaN()) R.color.muted else R.color.on_bg)
        c.drawText(Units.n(wind), cx, cy + r * 0.12f, big)
        c.drawText(Units.wind.label, cx, cy + r * 0.32f, small)
        if (!gust.isNaN()) c.drawText("raf. ${Units.n(gust)}", cx, cy + r * 0.52f, small)
    }
}
