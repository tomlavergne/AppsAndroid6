package fr.outils.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import fr.outils.data.Angles
import fr.outils.data.Protractor
import fr.outils.data.Ruler
import fr.suite.core.ui.Accent
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Couleurs et pinceaux communs aux vues dessinées. */
abstract class ToolView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    protected val dp = resources.displayMetrics.density
    protected val primary = Accent.primary(ctx)
    protected val onBg = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.on_bg)
    protected val muted = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
    protected val surface = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.surface_high)
    protected val red = Color.rgb(229, 57, 53)
    protected val good = Color.rgb(67, 160, 71)
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    protected val rect = RectF()
    protected val path = Path()
}

/** Cadran de boussole : tourne avec le cap ; repère fixe en haut. */
class DialView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ToolView(ctx, attrs) {
    /** Cap en degrés (0 = nord en haut). */
    var heading = 0f
        set(v) { field = v; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val s = min(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 16 * dp
        // Repère fixe
        fill.color = red
        path.reset()
        path.moveTo(cx - 9 * dp, cy - r - 14 * dp); path.lineTo(cx + 9 * dp, cy - r - 14 * dp); path.lineTo(cx, cy - r + 2 * dp); path.close()
        c.drawPath(path, fill)
        c.save()
        c.rotate(-heading, cx, cy)
        for (d in 0 until 360 step 5) {
            val major = d % 30 == 0
            line.color = if (major) onBg else muted
            line.strokeWidth = if (major) 2.5f * dp else 1.2f * dp
            val len = if (major) 16 * dp else if (d % 10 == 0) 10 * dp else 6 * dp
            val a = Math.toRadians(d.toDouble())
            val sx = cx + (r * sin(a)).toFloat()
            val sy = cy - (r * cos(a)).toFloat()
            val ex = cx + ((r - len) * sin(a)).toFloat()
            val ey = cy - ((r - len) * cos(a)).toFloat()
            c.drawLine(sx, sy, ex, ey, line)
        }
        val labels = mapOf(0 to "N", 90 to "E", 180 to "S", 270 to "O")
        for (d in 0 until 360 step 30) {
            val a = Math.toRadians(d.toDouble())
            val cardinal = labels[d]
            text.textSize = if (cardinal != null) 26 * dp else 13 * dp
            text.color = if (d == 0) red else if (cardinal != null) onBg else muted
            text.isFakeBoldText = cardinal != null
            val rr = r - if (cardinal != null) 44 * dp else 36 * dp
            val x = cx + (rr * sin(a)).toFloat()
            val y = cy - (rr * cos(a)).toFloat()
            c.save()
            c.rotate(d.toFloat(), x, y)
            c.drawText(cardinal ?: "$d", x, y - (text.descent() + text.ascent()) / 2, text)
            c.restore()
        }
        // Aiguille : nord rouge, sud gris
        val n = r * 0.45f
        fill.color = red
        path.reset(); path.moveTo(cx, cy - n); path.lineTo(cx - 10 * dp, cy); path.lineTo(cx + 10 * dp, cy); path.close()
        c.drawPath(path, fill)
        fill.color = muted
        path.reset(); path.moveTo(cx, cy + n); path.lineTo(cx - 10 * dp, cy); path.lineTo(cx + 10 * dp, cy); path.close()
        c.drawPath(path, fill)
        c.restore()
        fill.color = onBg
        c.drawCircle(cx, cy, 5 * dp, fill)
    }
}

/** Niveau à bulle : rond (téléphone à plat) ou tube (téléphone debout). */
class BubbleView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ToolView(ctx, attrs) {
    private var flat = true
    /** À plat : inclinaisons gauche-droite et avant-arrière ; debout : [tx] seul. En degrés. */
    private var tx = 0f
    private var ty = 0f
    private val range = 15f

    fun show(flat: Boolean, x: Float, y: Float) {
        this.flat = flat; tx = x; ty = y
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val level = if (flat) abs(tx) < 0.5f && abs(ty) < 0.5f else abs(tx) < 0.5f
        val col = if (level) good else primary
        line.color = muted
        line.strokeWidth = 2 * dp
        if (flat) {
            val r = min(cx, cy) - 8 * dp
            fill.color = surface
            c.drawCircle(cx, cy, r, fill)
            c.drawCircle(cx, cy, r * 0.5f, line)
            c.drawCircle(cx, cy, 24 * dp, line)
            c.drawLine(cx - r, cy, cx + r, cy, line)
            c.drawLine(cx, cy - r, cx, cy + r, line)
            // La bulle monte du côté le plus haut : à l'opposé de la pente.
            val bx = cx - (tx.coerceIn(-range, range) / range) * (r - 22 * dp)
            val by = cy + (ty.coerceIn(-range, range) / range) * (r - 22 * dp)
            fill.color = ColorUtils.setAlphaComponent(col, 220)
            c.drawCircle(bx, by, 20 * dp, fill)
        } else {
            val w = width - 32 * dp
            val h = 56 * dp
            rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            fill.color = surface
            c.drawRoundRect(rect, h / 2, h / 2, fill)
            c.drawLine(cx - 30 * dp, rect.top, cx - 30 * dp, rect.bottom, line)
            c.drawLine(cx + 30 * dp, rect.top, cx + 30 * dp, rect.bottom, line)
            val bx = cx - (tx.coerceIn(-range, range) / range) * (w / 2 - h / 2)
            fill.color = ColorUtils.setAlphaComponent(col, 220)
            rect.set(bx - 26 * dp, cy - 20 * dp, bx + 26 * dp, cy + 20 * dp)
            c.drawRoundRect(rect, 20 * dp, 20 * dp, fill)
        }
    }
}

/** Sonomètre : historique des dernières secondes et seuils de bruit. */
class MeterView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ToolView(ctx, attrs) {
    private val history = FloatArray(300)
    private var count = 0

    fun add(db: Float) {
        System.arraycopy(history, 1, history, 0, history.size - 1)
        history[history.size - 1] = db
        if (count < history.size) count++
        invalidate()
    }

    fun clear() { count = 0; invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val top = 8 * dp
        val bottom = h - 8 * dp
        fun yOf(db: Float) = bottom - (db.coerceIn(20f, 120f) - 20f) / 100f * (bottom - top)
        text.textSize = 11 * dp
        text.textAlign = Paint.Align.LEFT
        text.color = muted
        line.strokeWidth = 1 * dp
        for (db in listOf(40, 60, 80, 100)) {
            line.color = if (db >= 80) ColorUtils.setAlphaComponent(red, 120) else ColorUtils.setAlphaComponent(muted, 90)
            val y = yOf(db.toFloat())
            c.drawLine(0f, y, w, y, line)
            c.drawText("$db", 4 * dp, y - 3 * dp, text)
        }
        if (count < 2) return
        val step = w / (history.size - 1)
        path.reset()
        for (i in history.size - count until history.size) {
            val x = i * step
            val y = yOf(history[i])
            if (i == history.size - count) path.moveTo(x, y) else path.lineTo(x, y)
        }
        line.color = primary
        line.strokeWidth = 2 * dp
        c.drawPath(path, line)
    }
}

/**
 * Règle à l'écran : centimètres à gauche, pouces à droite, sur toute la hauteur.
 * Deux traits mobiles mesurent un objet posé sur l'écran.
 */
class RulerView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ToolView(ctx, attrs) {
    var pxPerMm = Ruler.pxPerMm(resources.displayMetrics.ydpi)
        set(v) { field = v; invalidate(); report() }
    private var a = -1f
    private var b = -1f
    private var dragging = 0
    /** Distance entre les deux traits, en millimètres. */
    var onMeasure: ((Float) -> Unit)? = null

    /** Étalonnage : deux traits espacés de la longueur d'une carte bancaire. */
    var calibrating = false
        set(v) { field = v; invalidate() }

    private fun report() { if (a >= 0) onMeasure?.invoke(abs(b - a) / pxPerMm) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (a < 0) { a = 0f; b = h * 0.5f; report() }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        line.color = onBg
        text.color = onBg
        text.textSize = 12 * dp
        // Centimètres (bord gauche)
        var mm = 0
        while (mm * pxPerMm <= h) {
            val y = mm * pxPerMm
            val len = when { mm % 10 == 0 -> 28 * dp; mm % 5 == 0 -> 18 * dp; else -> 10 * dp }
            line.strokeWidth = if (mm % 10 == 0) 1.6f * dp else 1f * dp
            c.drawLine(0f, y, len, y, line)
            if (mm % 10 == 0 && mm > 0) { text.textAlign = Paint.Align.LEFT; c.drawText("${mm / 10}", len + 4 * dp, y + 4 * dp, text) }
            mm++
        }
        // Pouces (bord droit), au seizième
        val pxPerInch16 = pxPerMm * 25.4f / 16f
        var s = 0
        while (s * pxPerInch16 <= h) {
            val y = s * pxPerInch16
            val len = when { s % 16 == 0 -> 28 * dp; s % 8 == 0 -> 20 * dp; s % 4 == 0 -> 14 * dp; else -> 8 * dp }
            line.strokeWidth = if (s % 16 == 0) 1.6f * dp else 1f * dp
            c.drawLine(w - len, y, w, y, line)
            if (s % 16 == 0 && s > 0) { text.textAlign = Paint.Align.RIGHT; c.drawText("${s / 16}", w - len - 4 * dp, y + 4 * dp, text) }
            s++
        }
        if (calibrating) {
            val y2 = Ruler.CARD_MM * pxPerMm
            line.color = red; line.strokeWidth = 2 * dp
            c.drawLine(0f, 0f, w, 0f, line)
            c.drawLine(0f, y2, w, y2, line)
            fill.color = ColorUtils.setAlphaComponent(red, 30)
            c.drawRect(0f, 0f, w, y2, fill)
            return
        }
        // Zone mesurée
        fill.color = ColorUtils.setAlphaComponent(primary, 40)
        c.drawRect(0f, min(a, b), w, maxOf(a, b), fill)
        line.color = primary; line.strokeWidth = 2.5f * dp
        for (y in floatArrayOf(a, b)) {
            c.drawLine(0f, y, w, y, line)
            fill.color = primary
            c.drawCircle(w / 2, y, 10 * dp, fill)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (calibrating) return false
        val y = e.y.coerceIn(0f, height.toFloat())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> dragging = if (abs(y - a) <= abs(y - b)) 1 else 2
            MotionEvent.ACTION_MOVE -> { if (dragging == 1) a = y else if (dragging == 2) b = y; invalidate(); report() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = 0
        }
        return true
    }
}

/**
 * Rapporteur à l'écran : deux branches issues d'un sommet, à placer au doigt (le sommet se déplace aussi).
 * Sur l'image de la caméra, mêmes branches, plus épaisses.
 */
class ProtractorView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ToolView(ctx, attrs) {
    var overCamera = false
        set(v) { field = v; invalidate() }
    private var vx = -1f
    private var vy = -1f
    /** Directions des deux branches, en degrés (0 = vers la droite, 90 = vers le haut). */
    private var a1 = 0f
    private var a2 = 60f
    private var dragging = 0
    var onAngle: ((Float) -> Unit)? = null

    val angle get() = Protractor.between(cos(rad(a1)), sin(rad(a1)), cos(rad(a2)), sin(rad(a2)))
    private fun rad(d: Float) = Math.toRadians(d.toDouble()).toFloat()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (vx < 0) { vx = w / 2f; vy = h * 0.75f }
        onAngle?.invoke(angle)
    }

    override fun onDraw(c: Canvas) {
        val r = min(width, height) * 0.42f
        val arm = hypot(width.toDouble(), height.toDouble()).toFloat()
        val ink = if (overCamera) Color.WHITE else onBg
        if (!overCamera) {
            // Graduations en demi-cercle
            line.color = muted
            for (d in 0..180 step 5) {
                val a = rad(d.toFloat())
                val len = if (d % 30 == 0) 18 * dp else if (d % 10 == 0) 12 * dp else 6 * dp
                line.strokeWidth = if (d % 30 == 0) 2 * dp else 1 * dp
                c.drawLine(vx + r * cos(a), vy - r * sin(a), vx + (r - len) * cos(a), vy - (r - len) * sin(a), line)
                if (d % 30 == 0) {
                    text.color = muted; text.textSize = 12 * dp; text.textAlign = Paint.Align.CENTER
                    c.drawText("$d", vx + (r - 32 * dp) * cos(a), vy - (r - 32 * dp) * sin(a) + 4 * dp, text)
                }
            }
        }
        // Arc entre les branches
        val sweep = Angles.diff(a1, a2).let { abs(it) }
        val from = if (Angles.norm(a2 - a1) <= 180f) -a2 else -a1
        fill.color = ColorUtils.setAlphaComponent(primary, 60)
        rect.set(vx - r * 0.35f, vy - r * 0.35f, vx + r * 0.35f, vy + r * 0.35f)
        c.drawArc(rect, from, sweep, true, fill)
        // Branches
        for (d in floatArrayOf(a1, a2)) {
            val a = rad(d)
            if (overCamera) { line.color = Color.BLACK; line.strokeWidth = 6 * dp; c.drawLine(vx, vy, vx + arm * cos(a), vy - arm * sin(a), line) }
            line.color = if (overCamera) Color.WHITE else primary
            line.strokeWidth = 3 * dp
            c.drawLine(vx, vy, vx + arm * cos(a), vy - arm * sin(a), line)
            fill.color = primary
            c.drawCircle(vx + r * 0.8f * cos(a), vy - r * 0.8f * sin(a), 12 * dp, fill)
        }
        fill.color = ink
        c.drawCircle(vx, vy, 8 * dp, fill)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val dx = e.x - vx
        val dy = vy - e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = if (hypot(dx, dy) < 40 * dp) 3 else {
                    val d = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    if (abs(Angles.diff(d, a1)) <= abs(Angles.diff(d, a2))) 1 else 2
                }
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                when (dragging) {
                    3 -> { vx = e.x.coerceIn(0f, width.toFloat()); vy = e.y.coerceIn(0f, height.toFloat()) }
                    1, 2 -> {
                        if (hypot(dx, dy) > 20 * dp) {
                            val d = Angles.norm(Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat())
                            if (dragging == 1) a1 = d else a2 = d
                        }
                    }
                }
                invalidate()
                onAngle?.invoke(angle)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = 0
        }
        return true
    }

    companion object {
        /** « 42° » ou « 4,5° » */
        fun label(a: Float): String = if (a >= 10) "${a.roundToInt()}°" else "%.1f°".format(a).replace('.', ',')
    }
}
