package fr.epure.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import fr.epure.launcher.databinding.ItemAppBinding
import kotlin.math.max

/**
 * Grille de l'accueil à cases fixes : [columns] colonnes, autant de rangées que la hauteur en permet.
 * Une vue d'icône par case (vide ou non) ; la case visée pendant un glisser est surlignée.
 */
class HomeGrid @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {

    private val density = resources.displayMetrics.density
    /** Taille des icônes en dp (selon les colonnes et le mode gants) ; les cases suivent. */
    var iconDp = 48
        set(value) {
            if (field != value) {
                field = value
                restyle()
            }
        }

    /** Noms sous les icônes ; sans eux, les cases sont plus basses et il y a plus de rangées. */
    var showLabels = true
        set(value) {
            if (field != value) {
                field = value
                restyle()
            }
        }

    /** Icône, marges et nom (48 dp → 86, 60 → 104, 72 → 122). */
    private val minCellHeight: Int
        get() = (iconDp + 38 + (iconDp - 48) / 2 - (if (showLabels) 0 else 22)).times(density).toInt()

    private val iconPx get() = (iconDp * density).toInt()

    var columns = 4
        set(value) {
            if (field != value) {
                field = value
                rebuild()
            }
        }

    var rows = 0
        private set

    val cellCount get() = rows * columns

    /** Appelé quand le nombre de cases change (taille de l'écran, colonnes). */
    var onCellsChanged: (() -> Unit)? = null

    val cells = mutableListOf<ItemAppBinding>()

    private var highlight = -1
    /** Vrai : cercle autour de l'icône (création de dossier / ajout) ; faux : toute la case. */
    private var highlightRing = false
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
    private val highlightRect = RectF()

    init {
        setWillNotDraw(false)
    }

    private val cellWidth get() = (width - paddingLeft - paddingRight) / columns
    private val cellHeight get() = if (rows == 0) 0 else (height - paddingTop - paddingBottom) / rows

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { rebuild() } // pas d'ajout de vues pendant une passe de mise en page
    }

    private fun rebuild() {
        val available = height - paddingTop - paddingBottom
        if (available <= 0) return
        val newRows = max(1, available / minCellHeight)
        val needed = newRows * columns
        if (newRows == rows && cells.size == needed) return
        rows = newRows
        val inflater = LayoutInflater.from(context)
        while (cells.size < needed) {
            val b = ItemAppBinding.inflate(inflater, this, false)
            style(b)
            cells += b
            addView(b.root)
        }
        while (cells.size > needed) removeView(cells.removeAt(cells.lastIndex).root)
        requestLayout()
        onCellsChanged?.invoke()
    }

    private fun style(b: ItemAppBinding) {
        val size = iconPx
        b.icon.layoutParams = b.icon.layoutParams.apply {
            width = size
            height = size
        }
        b.label.visibility = if (showLabels) View.VISIBLE else View.GONE
        b.label.textSize = when { iconDp >= 72 -> 15f; iconDp >= 60 -> 13f; else -> 12f }
    }

    /** Réglage changé : toutes les cases sont restylées, puis le nombre de rangées est recalculé. */
    private fun restyle() {
        cells.forEach(::style)
        rows = 0 // force le recalcul et l'appel de onCellsChanged
        rebuild()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        if (rows == 0) return
        val cw = (w - paddingLeft - paddingRight) / columns
        val ch = (h - paddingTop - paddingBottom) / rows
        val wSpec = MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY)
        val hSpec = MeasureSpec.makeMeasureSpec(ch, MeasureSpec.AT_MOST)
        for (i in 0 until childCount) getChildAt(i).measure(wSpec, hSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (rows == 0) return
        val cw = cellWidth
        val ch = cellHeight
        cells.forEachIndexed { i, cell ->
            val v = cell.root
            val left = paddingLeft + (i % columns) * cw
            val top = paddingTop + (i / columns) * ch + (ch - v.measuredHeight) / 2
            v.layout(left, top, left + v.measuredWidth, top + v.measuredHeight)
        }
    }

    /** Case sous le point (coordonnées de la grille), ou -1. */
    fun cellAt(x: Float, y: Float): Int {
        if (rows == 0) return -1
        val c = ((x - paddingLeft) / cellWidth).toInt()
        val r = ((y - paddingTop) / cellHeight).toInt()
        if (x < paddingLeft || y < paddingTop || c !in 0 until columns || r !in 0 until rows) return -1
        return r * columns + c
    }

    fun setHighlight(cell: Int, ring: Boolean = false) {
        if (cell == highlight && ring == highlightRing) return
        highlight = cell
        highlightRing = ring
        invalidate()
    }

    /** Zone de l'icône de la case (coordonnées de la grille), pour savoir si on vise son centre. */
    fun iconRect(cell: Int, out: RectF): Boolean {
        val b = cells.getOrNull(cell) ?: return false
        val v = b.root
        val i = b.icon
        out.set(
            (v.left + i.left).toFloat(), (v.top + i.top).toFloat(),
            (v.left + i.right).toFloat(), (v.top + i.bottom).toFloat(),
        )
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (highlight < 0 || rows == 0) return
        if (highlightRing && iconRect(highlight, highlightRect)) {
            val r = highlightRect.width() * 0.72f
            canvas.drawCircle(highlightRect.centerX(), highlightRect.centerY(), r, highlightPaint)
            canvas.drawCircle(highlightRect.centerX(), highlightRect.centerY(), r, ringPaint)
            return
        }
        val cw = cellWidth
        val ch = cellHeight
        val inset = 4 * density
        val left = paddingLeft + (highlight % columns) * cw
        val top = paddingTop + (highlight / columns) * ch
        highlightRect.set(left + inset, top + inset, left + cw - inset, top + ch - inset)
        canvas.drawRoundRect(highlightRect, 16 * density, 16 * density, highlightPaint)
    }

    /** Vue de la case [cell], ou null. */
    fun viewAt(cell: Int): View? = cells.getOrNull(cell)?.root
}
