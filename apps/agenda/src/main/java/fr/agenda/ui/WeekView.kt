package fr.agenda.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import fr.agenda.R
import fr.agenda.data.Columns
import fr.agenda.data.Days
import fr.agenda.data.Item
import fr.agenda.data.Kind
import fr.suite.core.ui.Accent
import kotlin.math.abs

/** Largeur de la colonne des heures, commune à l'en-tête et à la grille. */
internal fun gutter(ctx: Context) = 44 * ctx.resources.displayMetrics.density

/**
 * Semaine en heures : 7 colonnes, un bloc par événement (côte à côte s'ils se chevauchent), ligne de
 * l'heure actuelle. Toucher un bloc l'ouvre ; toucher un créneau vide crée un événement à cette heure.
 */
class WeekView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var onItem: (Item) -> Unit = {}
    var onSlot: (day: Int, minute: Int) -> Unit = { _, _ -> }
    var onSwipe: (Int) -> Unit = {}

    private var monday = Days.monday(Days.today())
    private data class Block(val item: Item, val day: Int, val rect: RectF)
    private var blocks: List<Block> = emptyList()
    private var items: List<Item> = emptyList()

    private val dp = resources.displayMetrics.density
    val hourH = 48 * dp
    private val left = gutter(ctx)

    private val onBg = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.on_bg)
    private val muted = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
    private val line = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.surface_high)
    private val primary = Accent.primary(ctx)

    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11 * dp; color = muted; textAlign = Paint.Align.RIGHT }
    private val stroke = Paint().apply { color = line; strokeWidth = 1 * dp }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f * dp; typeface = Typeface.DEFAULT_BOLD }

    fun show(monday: Int, items: List<Item>) {
        this.monday = monday
        this.items = items.filter { it.kind == Kind.EVENT && !it.allDay }
        blocks = emptyList()
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (hourH * 24 + 8 * dp).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { blocks = emptyList() }

    private fun layoutBlocks() {
        val cw = (width - left) / 7f
        val out = ArrayList<Block>()
        for (k in 0 until 7) {
            val day = Days.add(monday, k)
            val today = items.filter { it.covers(day) }
            val spans = today.map { i ->
                val s = if (i.startDay == day) i.startMin else 0
                val e = if (i.endDay == day) i.endMin else 1440
                s to maxOf(e, s)
            }
            Columns.place(spans).forEach { slot ->
                val (s, e) = spans[slot.index]
                val w = cw / slot.columns
                val x = left + cw * k + w * slot.column
                val top = top0 + s / 60f * hourH
                val bottom = top0 + maxOf(e, s + 20) / 60f * hourH
                out += Block(today[slot.index], day, RectF(x + 1 * dp, top + 1 * dp, x + w - 1 * dp, bottom - 1 * dp))
            }
        }
        blocks = out
    }

    private val top0 get() = 4 * dp

    override fun onDraw(c: Canvas) {
        if (blocks.isEmpty() && items.isNotEmpty()) layoutBlocks()
        val cw = (width - left) / 7f
        val today = Days.today()
        // Colonne d'aujourd'hui légèrement teintée.
        val ti = Days.between(monday, today)
        if (ti in 0..6) {
            fill.color = ColorUtils.setAlphaComponent(primary, 18)
            c.drawRect(left + cw * ti, 0f, left + cw * (ti + 1), height.toFloat(), fill)
        }
        for (h in 0..24) {
            val y = top0 + h * hourH
            c.drawLine(left, y, width.toFloat(), y, stroke)
            if (h in 1..23) c.drawText("%d:00".format(h), left - 6 * dp, y + 4 * dp, label)
        }
        for (k in 0..7) c.drawLine(left + cw * k, 0f, left + cw * k, height.toFloat(), stroke)
        val r = 4 * dp
        for (b in blocks) {
            fill.color = ColorUtils.setAlphaComponent(b.item.color, 225)
            c.drawRoundRect(b.rect, r, r, fill)
            title.color = if (ColorUtils.calculateLuminance(b.item.color) > 0.5) 0xFF1B1B1B.toInt() else 0xFFFFFFFF.toInt()
            val avail = b.rect.width() - 6 * dp
            if (avail <= 4 * dp) continue
            val lines = ((b.rect.height() - 4 * dp) / (title.textSize * 1.15f)).toInt().coerceAtLeast(1)
            var y = b.rect.top + 3 * dp - title.ascent()
            // Titre sur plusieurs lignes si la place le permet, coupé mot à mot.
            var rest = b.item.title
            for (n in 0 until lines) {
                if (rest.isEmpty() || y > b.rect.bottom) break
                val count = title.breakText(rest, true, avail, null)
                val chunk = if (n == lines - 1 || count >= rest.length) TextUtils.ellipsize(rest, title, avail, TextUtils.TruncateAt.END).toString()
                else rest.substring(0, rest.lastIndexOf(' ', count).takeIf { it > 0 } ?: count)
                c.drawText(chunk, b.rect.left + 3 * dp, y, title)
                rest = rest.substring(minOf(rest.length, chunk.length)).trimStart()
                y += title.textSize * 1.15f
            }
        }
        if (ti in 0..6) {
            val m = Days.minuteOf(System.currentTimeMillis())
            val y = top0 + m / 60f * hourH
            fill.color = primary
            c.drawCircle(left + cw * ti, y, 4 * dp, fill)
            fill.strokeWidth = 2 * dp
            c.drawLine(left + cw * ti, y, left + cw * (ti + 1), y, fill)
        }
    }

    /** Défilement vertical pour montrer [minute] vers le haut de l'écran. */
    fun yOf(minute: Int) = (top0 + minute / 60f * hourH).toInt()

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (e.x < left) return false
            blocks.lastOrNull { it.rect.contains(e.x, e.y) }?.let { onItem(it.item); return true }
            val col = ((e.x - left) / ((width - left) / 7f)).toInt().coerceIn(0, 6)
            val minute = (((e.y - top0) / hourH) * 60).toInt().coerceIn(0, 1439) / 30 * 30
            onSlot(Days.add(monday, col), minute)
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

/** En-tête de la semaine : jour et numéro, puis jusqu'à 3 éléments sur la journée entière par jour. */
class WeekHeader @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var onDay: (Int) -> Unit = {}

    private var monday = Days.monday(Days.today())
    private var byDay: Map<Int, List<Item>> = emptyMap()
    private var rows = 0

    private val dp = resources.displayMetrics.density
    private val left = gutter(ctx)
    private val headH = 44 * dp
    private val chipH = 18 * dp

    private val onBg = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.on_bg)
    private val muted = ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.muted)
    private val primary = Accent.primary(ctx)
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 11 * dp; color = muted }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 16 * dp }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chip = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f * dp }
    private val rect = RectF()

    fun show(monday: Int, items: List<Item>) {
        this.monday = monday
        val days = (0 until 7).map { Days.add(monday, it) }
        byDay = days.associateWith { d -> fr.agenda.data.Items.ofDay(items.filter { it.allDay || it.kind != Kind.EVENT }, d) }
        rows = byDay.values.maxOfOrNull { minOf(it.size, 3) } ?: 0
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (headH + rows * (chipH + 2 * dp) + 6 * dp).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cw = (width - left) / 7f
        val today = Days.today()
        for (k in 0 until 7) {
            val day = Days.add(monday, k)
            val cx = left + cw * k + cw / 2
            c.drawText(Days.SHORT_WEEKDAYS[k].dropLast(1), cx, 15 * dp, name)
            if (day == today) { fill.color = primary; c.drawCircle(cx, 30 * dp, 13 * dp, fill) }
            num.color = if (day == today) com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary) else onBg
            num.typeface = if (day == today) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.drawText(Days.dom(day).toString(), cx, 30 * dp - (num.descent() + num.ascent()) / 2, num)
            val list = byDay[day].orEmpty()
            list.take(3).forEachIndexed { i, item ->
                val top = headH + i * (chipH + 2 * dp)
                val shownMore = i == 2 && list.size > 3
                fill.color = if (shownMore) muted else ColorUtils.setAlphaComponent(item.color, if (item.kind == Kind.TASK && item.done) 90 else 220)
                rect.set(left + cw * k + 1 * dp, top, left + cw * (k + 1) - 1 * dp, top + chipH)
                c.drawRoundRect(rect, 3 * dp, 3 * dp, fill)
                chip.color = if (ColorUtils.calculateLuminance(fill.color) > 0.5) 0xFF1B1B1B.toInt() else 0xFFFFFFFF.toInt()
                val text = if (shownMore) "+${list.size - 2}" else item.title
                c.drawText(TextUtils.ellipsize(text, chip, rect.width() - 4 * dp, TextUtils.TruncateAt.END).toString(), rect.left + 2 * dp, rect.centerY() - (chip.descent() + chip.ascent()) / 2, chip)
            }
        }
    }

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (e.x < left) return false
            onDay(Days.add(monday, ((e.x - left) / ((width - left) / 7f)).toInt().coerceIn(0, 6)))
            return true
        }
    })

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = gestures.onTouchEvent(event) || super.onTouchEvent(event)
}
