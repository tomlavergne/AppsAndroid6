package fr.telephone.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import fr.telephone.R
import kotlin.math.abs

/**
 * Appel entrant : un rond à glisser vers le haut pour décrocher, vers le bas pour refuser.
 * Un simple toucher fait sauter le rond pour montrer le geste. Actions d'accessibilité
 * « Décrocher » et « Refuser ».
 */
class SwipeAnswerView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var onAnswer: (() -> Unit)? = null
    var onDecline: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val radius = 36 * density
    private val answer = ContextCompat.getColor(ctx, R.color.answer)
    private val hangup = ContextCompat.getColor(ctx, R.color.hangup)
    private val muted = ContextCompat.getColor(ctx, R.color.incall_muted)
    private val circle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textAlign = Paint.Align.CENTER; textSize = 15 * density }
    private val icon: Drawable = ContextCompat.getDrawable(ctx, R.drawable.ic_call)!!.mutate().apply { setTint(Color.WHITE) }
    private val iconEnd: Drawable = ContextCompat.getDrawable(ctx, R.drawable.ic_call_end)!!.mutate().apply { setTint(Color.WHITE) }

    /** Décalage du rond depuis le centre, négatif vers le haut. */
    private var offset = 0f
    private var downY = 0f
    private var dragging = false
    private var done = false
    private var pulse = 0f
    private val pulseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
    }

    init {
        isFocusable = true
        contentDescription = "Appel entrant. Glisser vers le haut pour décrocher, vers le bas pour refuser"
        ViewCompat.addAccessibilityAction(this, "Décrocher") { _, _ -> finish(true); true }
        ViewCompat.addAccessibilityAction(this, "Refuser") { _, _ -> finish(false); true }
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, "Décrocher") { _, _ -> finish(true); true }
    }

    /** Remet le rond au centre (nouvel appel entrant). */
    fun reset() {
        done = false; offset = 0f; invalidate()
    }

    private val limit get() = height / 2f - radius - 8 * density
    private val threshold get() = limit * 0.7f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulseAnim.start()
    }

    override fun onDetachedFromWindow() {
        pulseAnim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawText("Glisser vers le haut pour décrocher", cx, 14 * density + text.textSize, text)
        canvas.drawText("Vers le bas pour refuser", cx, height - 14 * density, text)
        val progress = (offset / limit).coerceIn(-1f, 1f)
        val color = when {
            progress < -0.05f -> blend(Color.WHITE, answer, -progress * 1.4f)
            progress > 0.05f -> blend(Color.WHITE, hangup, progress * 1.4f)
            else -> answer
        }
        if (!dragging && !done) {
            halo.color = answer
            halo.alpha = ((1 - pulse) * 90).toInt()
            canvas.drawCircle(cx, cy, radius * (1 + pulse * 0.8f), halo)
        }
        circle.color = if (progress in -0.05f..0.05f) answer else color
        val y = cy + offset
        canvas.drawCircle(cx, y, radius, circle)
        val d = if (progress > 0.3f) iconEnd else icon
        val s = (14 * density).toInt()
        d.setBounds((cx - s).toInt(), (y - s).toInt(), (cx + s).toInt(), (y + s).toInt())
        d.draw(canvas)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt(),
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return false
        val cy = height / 2f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Le geste part du rond (ou tout près).
                if (abs(e.y - cy) > radius * 1.8f || abs(e.x - width / 2f) > radius * 2.5f) return false
                downY = e.y; dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                offset = (e.y - downY).coerceIn(-limit, limit)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                when {
                    e.actionMasked == MotionEvent.ACTION_UP && offset <= -threshold -> finish(true)
                    e.actionMasked == MotionEvent.ACTION_UP && offset >= threshold -> finish(false)
                    abs(offset) < 6 * density && e.actionMasked == MotionEvent.ACTION_UP -> hint()
                    else -> animateTo(0f)
                }
            }
        }
        return true
    }

    private fun finish(accept: Boolean) {
        if (done) return
        done = true
        animateTo(if (accept) -limit else limit)
        if (accept) onAnswer?.invoke() else onDecline?.invoke()
    }

    /** Toucher sans glisser : le rond saute vers le haut pour montrer le geste. */
    private fun hint() {
        ValueAnimator.ofFloat(0f, -radius * 1.2f, 0f).apply {
            duration = 600; interpolator = DecelerateInterpolator()
            addUpdateListener { offset = it.animatedValue as Float; invalidate() }
        }.start()
    }

    private fun animateTo(target: Float) {
        ValueAnimator.ofFloat(offset, target).apply {
            duration = 220; interpolator = OvershootInterpolator(1.2f)
            addUpdateListener { offset = it.animatedValue as Float; invalidate() }
        }.start()
    }
}
