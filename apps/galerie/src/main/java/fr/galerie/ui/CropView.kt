package fr.galerie.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min

/**
 * Image tournée par quarts de tour, avec un cadre de recadrage déplaçable : coins, bords, ou tout le cadre.
 * Le cadre est gardé en fractions (0-1) de l'image tournée : [crop].
 */
class CropView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var bitmap: Bitmap? = null
        set(v) { field = v; resetCrop() }

    /** 0, 90, 180 ou 270. */
    var rotation90 = 0
        private set

    /** Rapport largeur/hauteur imposé au cadre, en pixels de l'image ; null = libre. */
    var ratio: Float? = null
        set(v) { field = v; resetCrop() }

    /** Appelé quand le doigt lâche le cadre. */
    var onChange: (() -> Unit)? = null

    /** Cadre gardé, en fractions de l'image tournée. */
    val crop = RectF(0f, 0f, 1f, 1f)

    private val density = resources.displayMetrics.density
    private val pad = 24 * density
    private val touch = 28 * density
    private val minSize = 48 * density

    private val shown = RectF() // image à l'écran
    private val frame = RectF() // cadre à l'écran
    private val m = Matrix()

    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2 * density }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF; style = Paint.Style.STROKE; strokeWidth = density }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    private val rotW get() = bitmap?.let { if (rotation90 % 180 == 0) it.width else it.height } ?: 1
    private val rotH get() = bitmap?.let { if (rotation90 % 180 == 0) it.height else it.width } ?: 1

    fun rotate(by: Int) {
        rotation90 = ((rotation90 + by) % 360 + 360) % 360
        resetCrop()
    }

    fun reset() {
        rotation90 = 0
        ratio = null
    }

    val changed get() = rotation90 != 0 || crop.left > 0.001f || crop.top > 0.001f || crop.right < 0.999f || crop.bottom < 0.999f

    /** Cadre entier, ou le plus grand cadre centré au bon rapport. */
    private fun resetCrop() {
        crop.set(0f, 0f, 1f, 1f)
        val r = ratio
        if (r != null) {
            val imgRatio = rotW.toFloat() / rotH
            if (imgRatio > r) {
                val w = r / imgRatio
                crop.set((1 - w) / 2, 0f, (1 + w) / 2, 1f)
            } else {
                val h = imgRatio / r
                crop.set(0f, (1 - h) / 2, 1f, (1 + h) / 2)
            }
        }
        invalidate()
    }

    private fun layoutImage() {
        val bmp = bitmap ?: return
        val availW = width - 2 * pad
        val availH = height - 2 * pad
        val s = min(availW / rotW, availH / rotH)
        val w = rotW * s
        val h = rotH * s
        shown.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        m.reset()
        m.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
        m.postRotate(rotation90.toFloat())
        m.postScale(s, s)
        m.postTranslate(shown.centerX(), shown.centerY())
        frame.set(
            shown.left + crop.left * w, shown.top + crop.top * h,
            shown.left + crop.right * w, shown.top + crop.bottom * h,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        layoutImage()
        canvas.drawBitmap(bmp, m, bmpPaint)
        // Assombrit ce qui sera retiré.
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(shown, Path.Direction.CW)
        path.addRect(frame, Path.Direction.CW)
        canvas.drawPath(path, shade)
        canvas.drawRect(frame, line)
        for (i in 1..2) {
            val x = frame.left + frame.width() * i / 3
            val y = frame.top + frame.height() * i / 3
            canvas.drawLine(x, frame.top, x, frame.bottom, grid)
            canvas.drawLine(frame.left, y, frame.right, y, grid)
        }
        val c = 16 * density
        listOf(frame.left to frame.top, frame.right to frame.top, frame.left to frame.bottom, frame.right to frame.bottom).forEach { (x, y) ->
            val dx = if (x == frame.left) c else -c
            val dy = if (y == frame.top) c else -c
            canvas.drawLine(x, y, x + dx, y, corner)
            canvas.drawLine(x, y, x, y + dy, corner)
        }
    }

    // --- Gestes ---

    private var dragL = false
    private var dragT = false
    private var dragR = false
    private var dragB = false
    private var moving = false
    private var lastX = 0f
    private var lastY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bitmap == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                layoutImage()
                val x = e.x
                val y = e.y
                val inY = y > frame.top - touch && y < frame.bottom + touch
                val inX = x > frame.left - touch && x < frame.right + touch
                dragL = inY && abs(x - frame.left) < touch
                dragR = inY && !dragL && abs(x - frame.right) < touch
                dragT = inX && abs(y - frame.top) < touch
                dragB = inX && !dragT && abs(y - frame.bottom) < touch
                if (ratio != null && (dragL || dragR) != (dragT || dragB)) {
                    // Rapport imposé : seuls les coins redimensionnent.
                    dragL = false; dragR = false; dragT = false; dragB = false
                }
                moving = !(dragL || dragR || dragT || dragB) && frame.contains(x, y)
                lastX = x; lastY = y
                parent?.requestDisallowInterceptTouchEvent(true)
                return dragL || dragR || dragT || dragB || moving
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                val dy = e.y - lastY
                lastX = e.x; lastY = e.y
                drag(dx, dy)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                moving = false; dragL = false; dragR = false; dragT = false; dragB = false
                onChange?.invoke()
            }
        }
        return true
    }

    private fun drag(dx: Float, dy: Float) {
        val f = RectF(frame)
        if (moving) {
            f.offset(dx.coerceIn(shown.left - f.left, shown.right - f.right), dy.coerceIn(shown.top - f.top, shown.bottom - f.bottom))
        } else {
            if (dragL) f.left = (f.left + dx).coerceIn(shown.left, f.right - minSize)
            if (dragR) f.right = (f.right + dx).coerceIn(f.left + minSize, shown.right)
            if (dragT) f.top = (f.top + dy).coerceIn(shown.top, f.bottom - minSize)
            if (dragB) f.bottom = (f.bottom + dy).coerceIn(f.top + minSize, shown.bottom)
            ratio?.let { keepRatio(f, it) }
        }
        crop.set(
            (f.left - shown.left) / shown.width(), (f.top - shown.top) / shown.height(),
            (f.right - shown.left) / shown.width(), (f.bottom - shown.top) / shown.height(),
        )
    }

    /** Coin tiré avec un rapport imposé : la hauteur suit la largeur, le coin opposé reste en place. */
    private fun keepRatio(f: RectF, r: Float) {
        var w = f.width()
        var h = w / r
        val maxH = if (dragT) f.bottom - shown.top else shown.bottom - f.top
        if (h > maxH) { h = maxH; w = h * r }
        if (dragL) f.left = f.right - w else f.right = f.left + w
        if (dragT) f.top = f.bottom - h else f.bottom = f.top + h
    }
}
