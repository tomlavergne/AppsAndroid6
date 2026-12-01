package fr.musique.ui.common

import fr.suite.core.ui.Accent
import android.content.Context
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import com.google.android.material.imageview.ShapeableImageView
import java.util.Locale

/** Image carrée : côté = largeur, ou le plus petit des deux côtés si la hauteur est imposée. */
class SquareImageView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null, def: Int = 0) :
    ShapeableImageView(ctx, attrs, def) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val side = if (hMode == MeasureSpec.EXACTLY) minOf(w, MeasureSpec.getSize(heightMeasureSpec)) else w
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY),
        )
    }
}

object Fmt {
    fun time(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        val h = s / 3600
        return if (h > 0) String.format(Locale.FRANCE, "%d:%02d:%02d", h, (s % 3600) / 60, s % 60)
        else String.format(Locale.FRANCE, "%d:%02d", s / 60, s % 60)
    }

    fun total(ms: Long): String {
        val min = ms / 60_000
        return if (min >= 60) "${min / 60} h ${String.format(Locale.FRANCE, "%02d", min % 60)} min" else "$min min"
    }

    fun count(n: Int, one: String, many: String) = "$n ${if (n > 1) many else one}"
}

/**
 * Conteneur du lecteur plein écran : on le tire vers le bas pour le fermer. Le glissement vertical
 * est intercepté au-dessus des boutons, mais pas sur la vue [exclude] (barre de progression).
 */
class DragDownLayout @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    var onDismiss: () -> Unit = {}
    var exclude: View? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var excluded = false
    private var tracker: VelocityTracker? = null

    private fun hitsExcluded(e: MotionEvent): Boolean {
        val v = exclude ?: return false
        val r = Rect()
        if (!v.getGlobalVisibleRect(r)) return false
        r.inset(0, -(12 * resources.displayMetrics.density).toInt()) // zone tactile un peu plus haute
        return r.contains(e.rawX.toInt(), e.rawY.toInt())
    }

    /** Vitesse mesurée en coordonnées écran : la vue elle-même se déplace pendant le geste. */
    private fun track(e: MotionEvent) {
        val c = MotionEvent.obtain(e)
        c.setLocation(e.rawX, e.rawY)
        tracker?.addMovement(c)
        c.recycle()
    }

    private fun start(e: MotionEvent) {
        downX = e.rawX
        downY = e.rawY
        dragging = false
        excluded = hitsExcluded(e)
        tracker?.recycle()
        tracker = VelocityTracker.obtain()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(e)
            MotionEvent.ACTION_MOVE -> if (!excluded && !dragging) {
                val dy = e.rawY - downY
                if (dy > slop && dy > abs(e.rawX - downX) * 1.5f) {
                    dragging = true
                    // on repart d'ici pour éviter un saut
                    downY = e.rawY - slop
                }
            }
        }
        track(e)
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(e)
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                if (!dragging && !excluded && dy > slop && dy > abs(e.rawX - downX) * 1.5f) dragging = true
                if (dragging) translationY = dy.coerceAtLeast(0f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    tracker?.computeCurrentVelocity(1000)
                    val vy = tracker?.yVelocity ?: 0f
                    if (e.actionMasked == MotionEvent.ACTION_UP && (translationY > height * 0.25f || vy > 1500f)) onDismiss()
                    else animate().translationY(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                }
                dragging = false
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }
}

/**
 * Indicateur du titre en cours : trois barres d'égaliseur, animées pendant la lecture et figées en
 * pause. Couleur d'accent du thème.
 */
class EqBarsView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Accent.primary(ctx) }
    private val bar = RectF()
    private val still = floatArrayOf(0.45f, 0.8f, 0.6f)

    var animating = false
        set(v) {
            if (field == v) return
            field = v
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val n = 3
        val gap = width * 0.14f
        val bw = (width - gap * (n - 1)) / n
        val t = SystemClock.uptimeMillis() / 1000f
        for (i in 0 until n) {
            val frac = if (animating) 0.3f + 0.7f * kotlin.math.abs(kotlin.math.sin(t * (4.1f + i * 1.7f) + i * 1.3f)) else still[i]
            val left = i * (bw + gap)
            bar.set(left, height * (1 - frac), left + bw, height.toFloat())
            canvas.drawRoundRect(bar, bw / 3, bw / 3, paint)
        }
        if (animating && isShown) postInvalidateOnAnimation()
    }
}

/**
 * Le curseur Material réserve une marge de chaque côté pour sa poignée : on la compense avec des
 * marges négatives pour que la barre occupe toute la largeur du contenu (alignée sur les textes).
 */
fun com.google.android.material.slider.Slider.fillWidth() {
    // Le parent rogne par défaut ce qui dépasse de sa marge intérieure : la poignée et le bout arrondi
    // de la barre seraient coupés net. On l'autorise à dessiner dans cette marge.
    (parent as? android.view.ViewGroup)?.apply {
        clipToPadding = false
        clipChildren = false
    }
    val apply = {
        // Les extrémités arrondies débordent d'une demi-épaisseur au-delà de la course : on la garde.
        val pad = trackSidePadding - trackHeight / 2
        (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { lp ->
            if (lp.marginStart != -pad) {
                lp.marginStart = -pad
                lp.marginEnd = -pad
                layoutParams = lp
            }
        }
    }
    if (isLaidOut) apply() else post { apply() }
}
