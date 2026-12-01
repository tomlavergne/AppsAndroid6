package fr.spotmarine.ui.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import fr.spotmarine.util.Fmt

/**
 * Graduation sous le curseur temporel : un trait par pas de 3 h, un trait long et le nom du jour
 * au premier pas de chaque journée, « 12h » vers midi quand il y a la place.
 * Les marges gauche/droite doivent correspondre à celles de la piste du curseur ([setInsets]).
 */
class TimeScaleView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var times = LongArray(0)
    private var insetStart = 16 * d
    private var insetEnd = 16 * d

    private val minor = Paint().apply { color = androidx.core.content.ContextCompat.getColor(ctx, fr.spotmarine.R.color.scale_minor); strokeWidth = 1 * d }
    private val major = Paint().apply { color = androidx.core.content.ContextCompat.getColor(ctx, fr.spotmarine.R.color.scale_major); strokeWidth = 1.5f * d }
    private val dayText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(ctx, fr.spotmarine.R.color.scale_day); textSize = 11f * d; isFakeBoldText = true
    }
    private val hourText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = androidx.core.content.ContextCompat.getColor(ctx, fr.spotmarine.R.color.muted); textSize = 10f * d; textAlign = Paint.Align.CENTER
    }

    fun setTimes(t: LongArray) { times = t; invalidate() }

    /** Aligne la graduation sur la piste du curseur (pixels). */
    fun setInsets(start: Int, end: Int) { insetStart = start.toFloat(); insetEnd = end.toFloat(); invalidate() }

    override fun onDraw(c: Canvas) {
        val n = times.size
        if (n < 2) return
        val left = insetStart
        val right = width - insetEnd
        val step = (right - left) / (n - 1)
        val textY = height - 4 * d
        var lastLabelEnd = -1f
        for (i in 0 until n) {
            val x = left + i * step
            val h = Fmt.hourOfDay(times[i])
            val newDay = i == 0 || Fmt.dayStart(times[i]) != Fmt.dayStart(times[i - 1])
            if (newDay) {
                c.drawLine(x, 0f, x, 8 * d, major)
                // Premier jour commencé tard : son nom écraserait celui du lendemain, on le saute
                if (i == 0) {
                    val next = (1 until n).firstOrNull { Fmt.dayStart(times[it]) != Fmt.dayStart(times[0]) } ?: n
                    if (next * step < dayText.measureText(Fmt.dayShort(times[0])) + 8 * d) continue
                }
                val label = Fmt.dayShort(times[i])
                val w = dayText.measureText(label)
                // Étiquette alignée sur le trait, décalée vers la gauche si elle déborde
                val tx = (x - 2 * d).coerceAtMost(width - w - 2 * d).coerceAtLeast(0f)
                if (tx > lastLabelEnd + 4 * d) {
                    c.drawText(label, tx, textY, dayText)
                    lastLabelEnd = tx + w
                }
            } else {
                c.drawLine(x, 0f, x, 5 * d, minor)
                if (h in 11..13) {
                    val w = hourText.measureText("12h")
                    if (x - w / 2 > lastLabelEnd + 4 * d && x + w / 2 < width) {
                        c.drawText("12h", x, textY, hourText)
                        lastLabelEnd = x + w / 2
                    }
                }
            }
        }
    }
}
