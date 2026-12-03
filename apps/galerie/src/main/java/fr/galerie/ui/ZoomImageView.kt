package fr.galerie.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

/**
 * Image zoomable : pincer, double toucher (×2,5 ou retour), glisser une fois zoomé.
 * Tant que l'image n'est pas zoomée, ou qu'elle est au bord, le glissement passe à la page voisine.
 */
class ZoomImageView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : AppCompatImageView(ctx, attrs) {
    var onTap: (() -> Unit)? = null

    private val base = Matrix()
    private val m = Matrix()
    private val v = FloatArray(9)
    private val rect = RectF()
    private var anim: ValueAnimator? = null

    init {
        scaleType = ScaleType.MATRIX
    }

    /** Zoom par rapport à l'image ajustée à l'écran (1 = entière). */
    val zoom: Float get() = scaleOf(m) / scaleOf(base).coerceAtLeast(1e-6f)

    private fun scaleOf(x: Matrix): Float { x.getValues(v); return v[Matrix.MSCALE_X] }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        reset()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        reset()
    }

    fun reset() {
        anim?.cancel()
        val d = drawable ?: return
        if (width == 0 || height == 0 || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return
        base.setRectToRect(
            RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat()),
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            Matrix.ScaleToFit.CENTER,
        )
        m.set(base)
        imageMatrix = m
    }

    private fun bounds(): RectF {
        val d = drawable ?: return rect.apply { setEmpty() }
        rect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(rect)
        return rect
    }

    /** Pas de bord noir quand l'image dépasse l'écran ; centrée sinon. */
    private fun fix() {
        val r = bounds()
        val dx = when {
            r.width() <= width -> (width - r.width()) / 2 - r.left
            r.left > 0 -> -r.left
            r.right < width -> width - r.right
            else -> 0f
        }
        val dy = when {
            r.height() <= height -> (height - r.height()) / 2 - r.top
            r.top > 0 -> -r.top
            r.bottom < height -> height - r.bottom
            else -> 0f
        }
        m.postTranslate(dx, dy)
        imageMatrix = m
    }

    private fun scaleBy(f: Float, x: Float, y: Float) {
        val target = (zoom * f).coerceIn(MIN, MAX)
        val k = target / zoom
        m.postScale(k, k, x, y)
        fix()
    }

    private fun animateTo(target: Float, x: Float, y: Float) {
        anim?.cancel()
        val from = zoom
        anim = ValueAnimator.ofFloat(from, target).apply {
            duration = 220
            addUpdateListener { scaleBy((it.animatedValue as Float) / zoom, x, y) }
            start()
        }
    }

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            scaleBy(d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap?.invoke()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            animateTo(if (zoom > 1.05f) 1f else DOUBLE, e.x, e.y)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (zoom <= 1.01f) return false
            val r = bounds()
            // Au bord, dans le sens du geste : on laisse la page voisine venir.
            val atEdge = (dx < 0 && r.left >= -0.5f) || (dx > 0 && r.right <= width + 0.5f)
            if (atEdge && abs(dx) > abs(dy) && e2.pointerCount == 1) {
                parent?.requestDisallowInterceptTouchEvent(false)
                return false
            }
            m.postTranslate(-dx, -dy)
            fix()
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) anim?.cancel()
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.pointerCount > 1) {
            parent?.requestDisallowInterceptTouchEvent(zoom > 1.01f || event.pointerCount > 1)
        }
        scaler.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && zoom < 1f) animateTo(1f, width / 2f, height / 2f)
        return true
    }

    /** Glissement horizontal possible dans l'image (pour le ViewPager). */
    override fun canScrollHorizontally(direction: Int): Boolean {
        if (zoom <= 1.01f) return false
        val r = bounds()
        return if (direction > 0) r.right > width + 0.5f else r.left < -0.5f
    }

    private companion object {
        const val MIN = 1f
        const val MAX = 5f
        const val DOUBLE = 2.5f
    }
}
