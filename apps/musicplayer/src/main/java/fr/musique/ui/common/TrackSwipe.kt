package fr.musique.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import fr.musique.R

/** Action déclenchée en glissant un titre ; [keep] = la ligne revient en place après l'action. */
class SwipeAction(
    val icon: Int,
    val label: String,
    val danger: Boolean = false,
    val keep: Boolean = true,
    val run: (row: Row.TrackRow, position: Int) -> Unit,
)

/**
 * Actions rapides sur les titres d'une liste : glisser vers la droite → [right], vers la gauche → [left].
 * Le fond révélé affiche l'icône et le libellé de l'action. Avec [drag], les titres se réordonnent
 * aussi par leur poignée (playlists) ; [onDrop] est appelé une fois le titre lâché.
 */
class TrackSwipe(
    ctx: Context,
    private val rows: RowsAdapter,
    private val enabled: () -> Boolean,
    private val right: SwipeAction,
    private val left: SwipeAction,
    private val drag: Boolean = false,
    private val onDrop: () -> Unit = {},
) : ItemTouchHelper.Callback() {
    private val density = ctx.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 14 * ctx.resources.displayMetrics.scaledDensity
        isFakeBoldText = true
    }
    private val rect = RectF()
    private var dragged = false

    override fun isLongPressDragEnabled() = false

    override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
        if (vh.bindingAdapter !== rows || !enabled()) return 0
        val pos = vh.bindingAdapterPosition
        if (pos < 0 || pos >= rows.itemCount || rows.getItem(pos) !is Row.TrackRow) return 0
        return makeMovementFlags(
            if (drag) ItemTouchHelper.UP or ItemTouchHelper.DOWN else 0,
            ItemTouchHelper.START or ItemTouchHelper.END,
        )
    }

    override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
        if (!drag || target.bindingAdapter !== rows || rows.getItem(target.bindingAdapterPosition) !is Row.TrackRow) return false
        rows.move(vh.bindingAdapterPosition, target.bindingAdapterPosition)
        dragged = true
        return true
    }

    override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
        val pos = vh.bindingAdapterPosition
        val row = rows.getItem(pos) as? Row.TrackRow ?: return
        val action = if (direction == ItemTouchHelper.END) right else left
        if (action.keep) rows.notifyItemChanged(pos) // la ligne revient en place
        action.run(row, pos)
    }

    override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 0.35f

    override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
        super.clearView(rv, vh)
        if (dragged) {
            dragged = false
            onDrop()
        }
    }

    override fun onChildDraw(
        c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder,
        dX: Float, dY: Float, actionState: Int, active: Boolean,
    ) {
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
            val v = vh.itemView
            val toRight = dX > 0
            val action = if (toRight) right else left
            val ctx = v.context
            val container = if (action.danger) ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.error)
            else MaterialColors.getColor(v, com.google.android.material.R.attr.colorPrimaryContainer)
            val onContainer = if (action.danger) ContextCompat.getColor(ctx, fr.suite.core.ui.R.color.bg)
            else MaterialColors.getColor(v, com.google.android.material.R.attr.colorOnPrimaryContainer)
            bg.color = container
            if (toRight) rect.set(v.left.toFloat(), v.top.toFloat(), v.left + dX, v.bottom.toFloat())
            else rect.set(v.right + dX, v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
            c.drawRect(rect, bg)

            val icon = ContextCompat.getDrawable(ctx, action.icon)?.mutate()
            val size = (24 * density).toInt()
            val margin = (20 * density).toInt()
            val top = v.top + (v.height - size) / 2
            text.color = onContainer
            icon?.setTint(onContainer)
            c.save()
            c.clipRect(rect)
            val textY = v.top + v.height / 2f - (text.descent() + text.ascent()) / 2
            if (toRight) {
                icon?.setBounds(v.left + margin, top, v.left + margin + size, top + size)
                c.drawText(action.label, v.left + margin + size + 12 * density, textY, text)
            } else {
                icon?.setBounds(v.right - margin - size, top, v.right - margin, top + size)
                c.drawText(action.label, v.right - margin - size - 12 * density - text.measureText(action.label), textY, text)
            }
            icon?.draw(c)
            c.restore()
        }
        super.onChildDraw(c, rv, vh, dX, dY, actionState, active)
    }

    fun attach(rv: RecyclerView): ItemTouchHelper = ItemTouchHelper(this).also { it.attachToRecyclerView(rv) }
}
