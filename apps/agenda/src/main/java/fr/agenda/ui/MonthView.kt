package fr.agenda.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import fr.agenda.R
import fr.agenda.data.Days
import fr.agenda.data.Item
import fr.agenda.data.Kind
import fr.suite.core.ui.Accent
import kotlin.math.abs

/**
 * Grille d'un mois (6 semaines, lundi en premier) : numéro du jour, pastilles des éléments,
 * aujourd'hui entouré, jour choisi plein. Glisser à gauche ou à droite change de mois.
 */
class MonthView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var onDay: (Int) -> Unit = {}
    var onSwipe: (Int) -> Unit = {}

    private var month = Days.firstOfMonth(Days.today())
    private var selected = 0
    private var today = Days.today()
    /** Jour → couleurs des pastilles (3 au plus), et jours fériés. */
    private var dots: Map<Int, List<Int>> = emptyMap()
    private var holidays: Set<Int> = emptySet()

    private val dp = resources.displayMetrics.density
    private val headerH = 24 * dp
    private val rowH = 52 * dp

    private val onBg = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.on_bg)
    private val muted = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
    private val primary = Accent.primary(ctx)
    private val onPrimary = com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary)

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 15 * dp }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12 * dp; color = muted }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = primary }

    fun show(month: Int, selected: Int, items: List<Item>) {
        this.month = Days.firstOfMonth(month)
        this.selected = selected
        this.today = Days.today()
        val start = Days.gridStart(month)
        val end = Days.add(start, 41)
        val map = HashMap<Int, MutableList<Int>>()
        val hol = HashSet<Int>()
        for (i in items) {
            if (i.kind == Kind.HOLIDAY) { hol += i.startDay; continue }
            var d = maxOf(i.startDay, start)
            val last = minOf(i.endDay, end)
            while (d <= last) {
                val l = map.getOrPut(d) { ArrayList() }
                if (l.size < 3 && !(i.kind == Kind.TASK && i.done)) l += i.color
                d = Days.add(d, 1)
            }
        }
        dots = map
        holidays = hol
        contentDescription = Days.monthTitle(month)
        invalidate()
    }

    fun select(day: Int) { selected = day; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (headerH + rowH * 6).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cw = width / 7f
        for (i in 0 until 7) c.drawText(Days.LETTERS[i], cw * i + cw / 2, headerH * 0.7f, small)
        val start = Days.gridStart(month)
        for (k in 0 until 42) {
            val day = Days.add(start, k)
            val cx = cw * (k % 7) + cw / 2
            val top = headerH + rowH * (k / 7)
            val cy = top + 20 * dp
            val inMonth = Days.month(day) == Days.month(month)
            val r = 15 * dp
            when {
                day == selected -> { fill.color = primary; c.drawCircle(cx, cy, r, fill) }
                day == today -> c.drawCircle(cx, cy, r, ring)
            }
            text.color = when {
                day == selected -> onPrimary
                !inMonth -> muted
                day == today -> primary
                else -> onBg
            }
            text.typeface = if (day == today || day == selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.alpha = if (inMonth) 255 else 120
            if (day in holidays && day != selected) text.color = primary.takeIf { day == today } ?: muted
            c.drawText(Days.dom(day).toString(), cx, cy - (text.descent() + text.ascent()) / 2, text)
            if (day in holidays) {
                fill.color = muted
                c.drawRect(cx - 6 * dp, cy + r + 2 * dp, cx + 6 * dp, cy + r + 3.5f * dp, fill)
            }
            val ds = dots[day].orEmpty()
            val gap = 7 * dp
            ds.forEachIndexed { i, col ->
                fill.color = col
                fill.alpha = if (inMonth) 255 else 120
                c.drawCircle(cx + (i - (ds.size - 1) / 2f) * gap, cy + r + 9 * dp, 2.5f * dp, fill)
                fill.alpha = 255
            }
        }
    }

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (e.y < headerH) return false
            val col = (e.x / (width / 7f)).toInt().coerceIn(0, 6)
            val row = ((e.y - headerH) / rowH).toInt().coerceIn(0, 5)
            val day = Days.add(Days.gridStart(month), row * 7 + col)
            playSoundEffect(android.view.SoundEffectConstants.CLICK)
            onDay(day)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vx) < abs(vy) * 1.5f || abs(vx) < 300 * dp) return false
            onSwipe(if (vx < 0) 1 else -1)
            return true
        }
    })

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = gestures.onTouchEvent(event) || super.onTouchEvent(event)
}
