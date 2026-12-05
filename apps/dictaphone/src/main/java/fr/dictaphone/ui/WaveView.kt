package fr.dictaphone.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import fr.dictaphone.data.Wave
import fr.suite.core.ui.Accent
import kotlin.math.abs

/**
 * Forme d'onde en barres.
 * - En direct ([live]) : les dernières mesures, la plus récente à droite.
 * - Sinon : tout l'enregistrement, la partie écoutée en couleur ; toucher ou glisser pour se déplacer.
 *   En mode coupe ([trimming]), deux poignées délimitent la partie gardée.
 */
class WaveView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val dp = resources.displayMetrics.density
    private val barW = 3 * dp
    private val gap = 2 * dp
    private val primary = Accent.primary(ctx)
    private val muted = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var live = false
    private var data = ByteArray(0)
    private var size = 0
    private var bars = FloatArray(0)
    private var barsKey = -1L

    /** Position de lecture, de 0 à 1. */
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    var trimming = false
        set(v) { field = v; invalidate() }
    var trimFrom = 0f
        private set
    var trimTo = 1f
        private set

    /** Pendant le glissement, puis au lâcher. */
    var onSeeking: ((Float) -> Unit)? = null
    var onSeek: ((Float) -> Unit)? = null
    var onTrim: ((Float, Float) -> Unit)? = null

    fun show(levels: ByteArray, count: Int) {
        data = levels
        size = count.coerceAtMost(levels.size)
        barsKey = -1
        invalidate()
    }

    fun setTrim(from: Float, to: Float) {
        trimFrom = from.coerceIn(0f, 1f)
        trimTo = to.coerceIn(trimFrom, 1f)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val mid = h / 2
        val n = ((w + gap) / (barW + gap)).toInt()
        if (n <= 0) return
        val minH = 2 * dp
        if (live) {
            // Une barre par mesure, la plus récente à droite.
            paint.color = primary
            val shown = minOf(n, size)
            for (i in 0 until shown) {
                val v = (data[size - shown + i].toInt() and 0xFF) / 255f
                val x = w - (shown - i) * (barW + gap) + gap
                val bh = maxOf(minH, v * (h - 4 * dp))
                rect.set(x, mid - bh / 2, x + barW, mid + bh / 2)
                c.drawRoundRect(rect, barW / 2, barW / 2, paint)
            }
            paint.color = muted
            for (i in 0 until n - shown) {
                val x = i * (barW + gap)
                rect.set(x, mid - minH / 2, x + barW, mid + minH / 2)
                c.drawRoundRect(rect, barW / 2, barW / 2, paint)
            }
            return
        }
        val key = size.toLong() * 100_000 + n
        if (key != barsKey) { bars = Wave.bars(data, size, n); barsKey = key }
        val dim = ColorUtils.setAlphaComponent(muted, 90)
        for (i in 0 until n) {
            val f = (i + 0.5f) / n
            val x = i * (barW + gap)
            val bh = maxOf(minH, bars[i] * (h - 4 * dp))
            paint.color = when {
                trimming && (f < trimFrom || f > trimTo) -> dim
                f <= progress -> primary
                else -> muted
            }
            rect.set(x, mid - bh / 2, x + barW, mid + bh / 2)
            c.drawRoundRect(rect, barW / 2, barW / 2, paint)
        }
        if (trimming) {
            paint.color = primary
            for (f in floatArrayOf(trimFrom, trimTo)) {
                val x = (f * w).coerceIn(1.5f * dp, w - 1.5f * dp)
                rect.set(x - 1.5f * dp, 0f, x + 1.5f * dp, h)
                c.drawRect(rect, paint)
                c.drawCircle(x, 6 * dp, 6 * dp, paint)
                c.drawCircle(x, h - 6 * dp, 6 * dp, paint)
            }
        } else if (size > 0) {
            paint.color = primary
            val x = (progress * w).coerceIn(1 * dp, w - 1 * dp)
            rect.set(x - 1 * dp, 0f, x + 1 * dp, h)
            c.drawRect(rect, paint)
        }
    }

    private var dragging = 0 // 1 : début, 2 : fin

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (live || size == 0 || width == 0) return false
        val f = (e.x / width).coerceIn(0f, 1f)
        if (trimming) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val dFrom = abs(e.x - trimFrom * width)
                    val dTo = abs(e.x - trimTo * width)
                    dragging = if (minOf(dFrom, dTo) > 48 * dp) 0 else if (dFrom <= dTo) 1 else 2
                    if (dragging != 0) parent.requestDisallowInterceptTouchEvent(true)
                    return dragging != 0
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging == 1) trimFrom = minOf(f, trimTo) else if (dragging == 2) trimTo = maxOf(f, trimFrom)
                    invalidate()
                    onTrim?.invoke(trimFrom, trimTo)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = 0
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); progress = f; onSeeking?.invoke(f) }
            MotionEvent.ACTION_MOVE -> { progress = f; onSeeking?.invoke(f) }
            MotionEvent.ACTION_UP -> { progress = f; onSeek?.invoke(f); performClick() }
            MotionEvent.ACTION_CANCEL -> onSeek?.invoke(progress)
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
