package fr.photo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Déclencheur : anneau blanc ; disque blanc (photo), rouge (vidéo), carré rouge pendant l'enregistrement. */
class ShutterView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    enum class Look { PHOTO, VIDEO, RECORDING, QR }

    private val dp = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var press = 0f
    private val red = Color.rgb(229, 57, 53)

    var look = Look.PHOTO
        set(v) { field = v; invalidate(); contentDescription = when (v) {
            Look.PHOTO -> "Prendre une photo"; Look.VIDEO -> "Filmer"; Look.RECORDING -> "Arrêter"; Look.QR -> "Lecture de QR code"
        } }

    init { isClickable = true; isFocusable = true; look = Look.PHOTO }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        ValueAnimator.ofFloat(press, if (pressed) 1f else 0f).apply {
            duration = 90
            addUpdateListener { press = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 2 * dp
        ring.strokeWidth = 4 * dp
        c.drawCircle(cx, cy, r - 2 * dp, ring)
        val inner = (r - 9 * dp) * (1f - 0.12f * press)
        when (look) {
            Look.PHOTO -> { fill.color = Color.WHITE; c.drawCircle(cx, cy, inner, fill) }
            Look.VIDEO -> { fill.color = red; c.drawCircle(cx, cy, inner, fill) }
            Look.RECORDING -> {
                fill.color = red
                val s = inner * 0.55f
                rect.set(cx - s, cy - s, cx + s, cy + s)
                c.drawRoundRect(rect, 6 * dp, 6 * dp, fill)
            }
            Look.QR -> { fill.color = Color.argb(70, 255, 255, 255); c.drawCircle(cx, cy, inner, fill) }
        }
    }
}

/** Par-dessus l'aperçu : cercle de mise au point, cadre de visée des QR codes. */
class OverlayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val dp = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val shade = Paint().apply { color = Color.argb(110, 0, 0, 0) }
    private val rect = RectF()
    private var focusX = 0f
    private var focusY = 0f
    private var focusAlpha = 0f
    private var focusAnim: ValueAnimator? = null

    var qrFrame = false
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun focusAt(x: Float, y: Float) {
        focusX = x; focusY = y
        focusAnim?.cancel()
        focusAnim = ValueAnimator.ofFloat(1f, 1f, 0f).apply {
            duration = 1600
            addUpdateListener { focusAlpha = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (qrFrame) {
            val side = min(width, height) * 0.7f
            val l = (width - side) / 2
            val t = (height - side) / 2
            rect.set(l, t, l + side, t + side)
            c.drawRect(0f, 0f, width.toFloat(), t, shade)
            c.drawRect(0f, t + side, width.toFloat(), height.toFloat(), shade)
            c.drawRect(0f, t, l, t + side, shade)
            c.drawRect(l + side, t, width.toFloat(), t + side, shade)
            stroke.strokeWidth = 4 * dp
            stroke.alpha = 255
            val k = side * 0.12f
            // Coins du cadre
            c.drawLine(l, t, l + k, t, stroke); c.drawLine(l, t, l, t + k, stroke)
            c.drawLine(l + side, t, l + side - k, t, stroke); c.drawLine(l + side, t, l + side, t + k, stroke)
            c.drawLine(l, t + side, l + k, t + side, stroke); c.drawLine(l, t + side, l, t + side - k, stroke)
            c.drawLine(l + side, t + side, l + side - k, t + side, stroke); c.drawLine(l + side, t + side, l + side, t + side - k, stroke)
        }
        if (focusAlpha > 0f) {
            stroke.strokeWidth = 2 * dp
            stroke.alpha = (255 * focusAlpha).toInt()
            c.drawCircle(focusX, focusY, 34 * dp, stroke)
        }
    }
}
