package fr.habitudes.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import fr.habitudes.data.Days
import fr.habitudes.data.Freq
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits
import fr.habitudes.data.History
import fr.habitudes.data.Kind
import kotlin.math.min
import fr.suite.core.ui.R as C

/** Aspect d'un jour pour une habitude. */
enum class Cell { DONE, PARTIAL, LAPSE, MISSED, TODO, OPEN, OFF, OUT }

object Cells {
    fun of(h: Habit, hist: History, day: Int, today: Int): Cell {
        val v = hist[day] ?: 0
        return when {
            day > today -> Cell.OUT
            h.kind == Kind.AVOID -> when {
                v > 0 -> Cell.LAPSE
                day < h.created -> Cell.OUT
                else -> Cell.DONE
            }
            Habits.done(h, v) -> Cell.DONE
            h.kind == Kind.AMOUNT && v > 0 -> Cell.PARTIAL
            day < h.created -> Cell.OUT
            !Habits.scheduled(h, day) -> Cell.OFF
            // Plusieurs fois par semaine ou par mois : un jour sans n'est pas un échec.
            h.effectiveFreq == Freq.WEEKLY || h.effectiveFreq == Freq.MONTHLY -> Cell.OPEN
            day == today -> Cell.TODO
            else -> Cell.MISSED
        }
    }
}

/** Peinture commune des jours (pastilles) : liste, mois. */
class DayPainter(private val view: View) {
    private val dp = view.resources.displayMetrics.density
    val primary = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary)
    private val onPrimary = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnPrimary)
    val onBg = ContextCompat.getColor(view.context, C.color.on_bg)
    val muted = ContextCompat.getColor(view.context, C.color.muted)
    private val outline = ContextCompat.getColor(view.context, C.color.outline)
    val outlineVariant = ContextCompat.getColor(view.context, C.color.outline_variant)
    val error = ContextCompat.getColor(view.context, C.color.error)
    private val bg = ContextCompat.getColor(view.context, C.color.bg)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val arc = RectF()

    fun draw(c: Canvas, cell: Cell, cx: Float, cy: Float, r: Float, label: String, today: Boolean, fraction: Float) {
        text.textSize = min(r * 0.85f, 14 * dp)
        text.typeface = if (today) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        var textColor = onBg
        when (cell) {
            Cell.DONE -> { fill.color = primary; c.drawCircle(cx, cy, r, fill); textColor = onPrimary }
            Cell.LAPSE -> { fill.color = error; c.drawCircle(cx, cy, r, fill); textColor = bg }
            Cell.PARTIAL -> {
                ring(c, cx, cy, r, outlineVariant, 2f)
                stroke.color = primary; stroke.strokeWidth = 3 * dp
                arc.set(cx - r + 1.5f * dp, cy - r + 1.5f * dp, cx + r - 1.5f * dp, cy + r - 1.5f * dp)
                c.drawArc(arc, -90f, 360f * fraction.coerceIn(0f, 1f), false, stroke)
            }
            Cell.TODO -> ring(c, cx, cy, r, primary, 2f)
            Cell.MISSED -> { ring(c, cx, cy, r, outline, 1f); textColor = muted }
            Cell.OPEN -> ring(c, cx, cy, r, outlineVariant, 1f)
            Cell.OFF -> textColor = muted
            Cell.OUT -> textColor = ColorUtils.setAlphaComponent(muted, 90)
        }
        if (today && cell != Cell.DONE && cell != Cell.LAPSE && cell != Cell.TODO) ring(c, cx, cy, r, primary, 2f)
        text.color = textColor
        c.drawText(label, cx, cy - (text.descent() + text.ascent()) / 2, text)
    }

    private fun ring(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, width: Float) {
        stroke.color = color
        stroke.strokeWidth = width * dp
        c.drawCircle(cx, cy, r - width * dp / 2, stroke)
    }
}

/** Base : retrouve la case touchée ; rendue cliquable pour l'accessibilité. */
abstract class DayTapView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    protected val dp = resources.displayMetrics.density
    protected val painter by lazy { DayPainter(this) }
    var onDay: ((Int) -> Unit)? = null
    private var downDay: Int? = null

    protected abstract fun dayAt(x: Float, y: Float): Int?

    @SuppressLint("ClickableViewAccessibility") // performClick appelé au relâché
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downDay = dayAt(e.x, e.y); return downDay != null }
            MotionEvent.ACTION_UP -> {
                val d = dayAt(e.x, e.y)
                if (d != null && d == downDay) { performClick(); onDay?.invoke(d) }
                downDay = null
            }
            MotionEvent.ACTION_CANCEL -> downDay = null
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/** Les 7 derniers jours d'une habitude (aujourd'hui à droite) : initiale du jour et pastille à toucher. */
class WeekView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : DayTapView(ctx, attrs) {
    private var habit: Habit? = null
    private var hist: History = emptyMap()
    private var today = 0

    fun bind(h: Habit, hist: History, today: Int) {
        habit = h; this.hist = hist; this.today = today
        contentDescription = "7 derniers jours"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (58 * dp).toInt())
    }

    override fun dayAt(x: Float, y: Float): Int? {
        if (habit == null || width == 0) return null
        val i = (x / (width / 7f)).toInt().coerceIn(0, 6)
        return today - 6 + i
    }

    override fun onDraw(c: Canvas) {
        val h = habit ?: return
        val cw = width / 7f
        val r = min(cw / 2 - 4 * dp, 17 * dp)
        val cy = height - r - 3 * dp
        for (i in 0..6) {
            val day = today - 6 + i
            val cx = cw * i + cw / 2
            painter.text.textSize = 11 * dp
            painter.text.typeface = android.graphics.Typeface.DEFAULT
            painter.text.color = if (day == today) painter.primary else painter.muted
            c.drawText(Days.LETTERS[Days.weekday(day)], cx, 12 * dp, painter.text)
            val cell = Cells.of(h, hist, day, today)
            painter.draw(c, cell, cx, cy, r, Days.ymd(day).third.toString(), day == today, (hist[day] ?: 0) / h.goal.coerceAtLeast(1).toFloat())
        }
    }
}

/** Un mois : initiales des jours puis les semaines ; toucher un jour passé le modifie. */
class MonthView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : DayTapView(ctx, attrs) {
    private var habit: Habit? = null
    private var hist: History = emptyMap()
    private var today = 0
    /** Premier jour du mois affiché. */
    var month = 0
        private set

    fun bind(h: Habit, hist: History, today: Int, month: Int) {
        habit = h; this.hist = hist; this.today = today; this.month = month
        requestLayout()
        invalidate()
    }

    private val head get() = 22 * dp
    private val rows: Int get() {
        val (y, m, _) = Days.ymd(month)
        return (Days.weekday(month) + Days.monthLength(y, m) + 6) / 7
    }

    private fun cellH(w: Int) = min(w / 7f, 48 * dp)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (head + rows * cellH(w)).toInt())
    }

    override fun dayAt(x: Float, y: Float): Int? {
        if (habit == null || y < head) return null
        val col = (x / (width / 7f)).toInt().coerceIn(0, 6)
        val row = ((y - head) / cellH(width)).toInt()
        val idx = row * 7 + col - Days.weekday(month)
        val (yy, m, _) = Days.ymd(month)
        if (idx < 0 || idx >= Days.monthLength(yy, m)) return null
        return month + idx
    }

    override fun onDraw(c: Canvas) {
        val h = habit ?: return
        val cw = width / 7f
        val ch = cellH(width)
        painter.text.textSize = 12 * dp
        painter.text.typeface = android.graphics.Typeface.DEFAULT
        painter.text.color = painter.muted
        for (i in 0..6) c.drawText(Days.LETTERS[i], cw * i + cw / 2, 14 * dp, painter.text)
        val (y, m, _) = Days.ymd(month)
        val first = Days.weekday(month)
        val r = min(cw, ch) / 2 - 4 * dp
        for (i in 0 until Days.monthLength(y, m)) {
            val day = month + i
            val pos = first + i
            val cx = cw * (pos % 7) + cw / 2
            val cy = head + ch * (pos / 7) + ch / 2
            painter.draw(c, Cells.of(h, hist, day, today), cx, cy, r, (i + 1).toString(), day == today, (hist[day] ?: 0) / h.goal.coerceAtLeast(1).toFloat())
        }
    }
}

/** L'année écoulée : une colonne par semaine, une case par jour, colorée quand c'est réussi. */
class YearView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val dp = resources.displayMetrics.density
    private val painter by lazy { DayPainter(this) }
    private var habit: Habit? = null
    private var hist: History = emptyMap()
    private var today = 0
    private val rect = RectF()
    private val weeks = 53

    fun bind(h: Habit, hist: History, today: Int) {
        habit = h; this.hist = hist; this.today = today
        contentDescription = "Réussites de l'année écoulée"
        invalidate()
    }

    private val head get() = 16 * dp

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (head + 7 * (w / weeks.toFloat())).toInt())
    }

    override fun onDraw(c: Canvas) {
        val h = habit ?: return
        val step = width / weeks.toFloat()
        val gap = maxOf(1f, step * 0.15f)
        val start = Days.weekStart(today) - (weeks - 1) * 7
        painter.text.textSize = 10 * dp
        painter.text.typeface = android.graphics.Typeface.DEFAULT
        painter.text.color = painter.muted
        painter.text.textAlign = Paint.Align.LEFT
        var lastMonth = -1
        var lastLabelX = -100f
        for (w in 0 until weeks) {
            val weekStart = start + w * 7
            val (_, m, d) = Days.ymd(weekStart + 6)
            val x = w * step
            if (m != lastMonth && d <= 7 && x - lastLabelX > 28 * dp && x < width - 20 * dp) {
                c.drawText(Days.MONTHS[m - 1].take(3), x, 11 * dp, painter.text)
                lastLabelX = x
            }
            lastMonth = m
            for (wd in 0..6) {
                val day = weekStart + wd
                if (day > today) continue
                val color = when (Cells.of(h, hist, day, today)) {
                    Cell.DONE -> painter.primary
                    Cell.PARTIAL -> ColorUtils.setAlphaComponent(painter.primary, 110)
                    Cell.LAPSE -> painter.error
                    Cell.MISSED, Cell.TODO, Cell.OPEN -> painter.outlineVariant
                    Cell.OFF, Cell.OUT -> ColorUtils.setAlphaComponent(painter.outlineVariant, 70)
                }
                painter.fill.color = color
                val y = head + wd * step
                rect.set(x + gap / 2, y + gap / 2, x + step - gap / 2, y + step - gap / 2)
                c.drawRoundRect(rect, step * 0.2f, step * 0.2f, painter.fill)
            }
        }
        painter.text.textAlign = Paint.Align.CENTER
    }
}
