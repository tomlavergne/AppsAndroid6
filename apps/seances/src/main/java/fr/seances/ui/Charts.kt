package fr.seances.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import fr.suite.core.ui.Accent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import fr.suite.core.ui.R as CoreR

private fun View.dp(v: Float) = v * resources.displayMetrics.density

/** Calendrier d'un mois (semaines du lundi au dimanche) : un disque sous les jours avec séance. */
class MonthView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private var year = 0
    private var month = 0
    private var marked: Set<Int> = emptySet()
    var selected: Int = 0
        set(v) { field = v; invalidate() }
    var onDay: (Int) -> Unit = {}

    private val accent = Accent.primary(ctx)
    private val onAccent = ContextCompat.getColor(ctx, CoreR.color.bg)
    private val fg = ContextCompat.getColor(ctx, CoreR.color.on_bg)
    private val muted = ContextCompat.getColor(ctx, CoreR.color.muted)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(14f) }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(12f); color = muted }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.5f) }
    private val days = listOf("L", "M", "M", "J", "V", "S", "D")

    /** Mois affiché ([month] de 0 à 11) et jours (1 à 31) qui ont une séance. */
    fun show(year: Int, month: Int, marked: Set<Int>) {
        this.year = year; this.month = month; this.marked = marked
        requestLayout(); invalidate()
    }

    private fun firstOffset(): Int {
        val c = Calendar.getInstance(); c.clear(); c.set(year, month, 1)
        return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
    }

    private fun daysInMonth(): Int {
        val c = Calendar.getInstance(); c.clear(); c.set(year, month, 1)
        return c.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    private fun rows() = (firstOffset() + daysInMonth() + 6) / 7

    private val headH get() = dp(24f)
    private val cellH get() = dp(40f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (headH + rows() * cellH).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cw = width / 7f
        days.forEachIndexed { i, d -> c.drawText(d, cw * (i + 0.5f), headH * 0.7f, head) }
        val today = Calendar.getInstance()
        val isThisMonth = today.get(Calendar.YEAR) == year && today.get(Calendar.MONTH) == month
        val off = firstOffset()
        val r = minOf(cw, cellH) * 0.38f
        for (d in 1..daysInMonth()) {
            val k = off + d - 1
            val cx = cw * (k % 7 + 0.5f)
            val cy = headH + cellH * (k / 7 + 0.5f)
            val has = d in marked
            if (has) { dot.color = accent; c.drawCircle(cx, cy, r, dot) }
            if (d == selected) { ring.color = if (has) fg else accent; c.drawCircle(cx, cy, r + dp(3f), ring) }
            else if (isThisMonth && d == today.get(Calendar.DAY_OF_MONTH)) { ring.color = muted; c.drawCircle(cx, cy, r, ring) }
            text.color = if (has) onAccent else fg
            text.typeface = if (has) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.drawText(d.toString(), cx, cy - (text.descent() + text.ascent()) / 2, text)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val col = (e.x / (width / 7f)).toInt()
            val row = ((e.y - headH) / cellH).toInt()
            val d = row * 7 + col - firstOffset() + 1
            if (e.y > headH && d in 1..daysInMonth()) { performClick(); onDay(d) }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/** Courbe de progression : un point par séance, axe des valeurs à gauche, dates en bas. */
class LineChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private var points: List<Pair<Long, Double>> = emptyList()
    private var format: (Double) -> String = { it.toString() }

    private val accent = Accent.primary(ctx)
    private val muted = ContextCompat.getColor(ctx, CoreR.color.muted)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2.5f); color = accent; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(accent, 40) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(muted, 60); strokeWidth = dp(1f) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = dp(11f) }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = dp(14f); textAlign = Paint.Align.CENTER }
    private val dateFmt = SimpleDateFormat("d MMM", Locale.FRANCE)

    fun show(points: List<Pair<Long, Double>>, format: (Double) -> String) {
        this.points = points; this.format = format
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(180f).toInt())
    }

    override fun onDraw(c: Canvas) {
        if (points.size < 2) {
            c.drawText(if (points.isEmpty()) "Pas encore de données" else "Une seule séance : la courbe viendra",
                width / 2f, height / 2f, empty)
            return
        }
        val left = dp(4f); val right = width - dp(8f); val top = dp(18f); val bottom = height - dp(22f)
        var min = points.minOf { it.second }; var max = points.maxOf { it.second }
        if (max - min < 1e-6) { min -= 1; max += 1 }
        val pad = (max - min) * 0.1; min -= pad; max += pad
        val t0 = points.first().first; val t1 = points.last().first
        fun x(i: Int, t: Long) = if (t1 > t0) left + (right - left) * (t - t0).toFloat() / (t1 - t0) else left + (right - left) * i / (points.size - 1f)
        fun y(v: Double) = (bottom - (bottom - top) * ((v - min) / (max - min))).toFloat()

        for (k in 0..2) { val gy = top + (bottom - top) * k / 2f; c.drawLine(left, gy, right, gy, grid) }
        c.drawText(format(max - pad), left, top - dp(4f), label)
        c.drawText(format(min + pad), left, bottom - dp(4f), label)

        val path = Path()
        points.forEachIndexed { i, (t, v) -> if (i == 0) path.moveTo(x(i, t), y(v)) else path.lineTo(x(i, t), y(v)) }
        val area = Path(path).apply { lineTo(x(points.size - 1, t1), bottom); lineTo(x(0, t0), bottom); close() }
        c.drawPath(area, fill)
        c.drawPath(path, line)
        points.forEachIndexed { i, (t, v) -> c.drawCircle(x(i, t), y(v), dp(3.5f), dot) }

        label.textAlign = Paint.Align.LEFT
        c.drawText(dateFmt.format(Date(t0)), left, height - dp(4f), label)
        label.textAlign = Paint.Align.RIGHT
        c.drawText(dateFmt.format(Date(t1)), right, height - dp(4f), label)
        label.textAlign = Paint.Align.LEFT
    }
}
