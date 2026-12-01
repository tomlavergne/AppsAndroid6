package fr.spotmarine.ui.spot

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import fr.spotmarine.R
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.TideEvent
import java.util.Locale

/** Courbe de hauteur d'eau sur une plage horaire, avec PM/BM et repère « maintenant ». */
class TideChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var time = LongArray(0)
    private var h = DoubleArray(0)
    private var events: List<TideEvent> = emptyList()
    private var from = 0L
    private var to = 0L
    private var now = 0L
    private var markerLabel = "Ici"

    private val primary = ContextCompat.getColor(ctx, R.color.primary)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = primary
    }
    private val area = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply { color = ContextCompat.getColor(ctx, R.color.outline_variant); strokeWidth = d }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.muted); textSize = 11f * d; textAlign = Paint.Align.CENTER
    }
    private val evText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.on_bg); textSize = 11.5f * d
        textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.on_bg) }
    private val nowLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.warn); strokeWidth = 1.5f * d
        pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
    }
    private val nowText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.warn); textSize = 11.5f * d; isFakeBoldText = true
    }
    private val path = Path()
    private val fillPath = Path()

    /** [now] : instant repéré sur la courbe ; [label] : texte après l'heure (« Ici » pour maintenant). */
    fun setData(time: LongArray, h: DoubleArray, events: List<TideEvent>, from: Long, to: Long, now: Long, label: String = "Ici") {
        this.time = time; this.h = h; this.events = events; this.from = from; this.to = to; this.now = now
        this.markerLabel = label
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val left = 8 * d; val right = width - 8 * d
        val top = 30 * d; val bottom = height - 48 * d
        val idx = time.indices.filter { time[it] in (from - 3600)..(to + 3600) && !h[it].isNaN() }
        if (idx.size < 3) {
            c.drawText("Marée indisponible", width / 2f, height / 2f, axis)
            return
        }
        var lo = idx.minOf { h[it] }; var hi = idx.maxOf { h[it] }
        if (hi - lo < 0.2) { hi += 0.1; lo -= 0.1 }
        fun x(t: Long) = left + (right - left) * ((t - from).toFloat() / (to - from))
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()

        for (k in 0..4) {
            val t = from + k * (to - from) / 4
            val xx = x(t)
            c.drawLine(xx, top - 6 * d, xx, bottom, grid)
            c.drawText(Fmt.h(t), xx.coerceIn(left + 12 * d, right - 12 * d), height - 6 * d, axis)
        }

        c.save()
        c.clipRect(left, 0f, right, height.toFloat())
        path.reset()
        val pts = idx.map { x(time[it]) to y(h[it]) }
        path.moveTo(pts[0].first, pts[0].second)
        for (i in 0 until pts.size - 1) {
            val p0 = pts[maxOf(i - 1, 0)]; val p1 = pts[i]; val p2 = pts[i + 1]; val p3 = pts[minOf(i + 2, pts.size - 1)]
            path.cubicTo(
                p1.first + (p2.first - p0.first) / 6, p1.second + (p2.second - p0.second) / 6,
                p2.first - (p3.first - p1.first) / 6, p2.second - (p3.second - p1.second) / 6,
                p2.first, p2.second,
            )
        }
        fillPath.set(path)
        fillPath.lineTo(pts.last().first, bottom)
        fillPath.lineTo(pts.first().first, bottom)
        fillPath.close()
        area.shader = LinearGradient(0f, top, 0f, bottom, (primary and 0x00FFFFFF) or 0x55000000, primary and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawPath(fillPath, area)
        c.drawPath(path, line)
        c.restore()

        for (e in events) {
            if (e.time < from || e.time > to) continue
            val ex = x(e.time); val ey = y(e.height)
            c.drawCircle(ex, ey, 3.5f * d, dot)
            val txt = (if (e.high) "PM " else "BM ") + Fmt.hm(e.time)
            val sub = String.format(Locale.FRANCE, "%.1f m", e.height)
            val tx = ex.coerceIn(left + 30 * d, right - 30 * d)
            if (e.high) {
                c.drawText(txt, tx, ey - 18 * d, evText); c.drawText(sub, tx, ey - 6 * d, axis)
            } else {
                c.drawText(txt, tx, ey + 16 * d, evText); c.drawText(sub, tx, ey + 28 * d, axis)
            }
        }

        if (now in from..to) {
            val nx = x(now)
            c.drawLine(nx, 14 * d, nx, bottom, nowLine)
            val label = "${Fmt.hm(now)} $markerLabel".trim()
            val w = nowText.measureText(label)
            val tx = if (nx + 4 * d + w > right) nx - 4 * d - w else nx + 4 * d
            c.drawText(label, tx, 12 * d, nowText)
            c.drawCircle(nx, y(fr.spotmarine.util.Tide.heightAt(time, h, now)), 4.5f * d, nowText)
        }
    }
}
