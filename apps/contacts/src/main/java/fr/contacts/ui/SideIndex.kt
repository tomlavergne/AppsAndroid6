package fr.contacts.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import fr.suite.core.ui.R as CoreR

/** Barre A-Z à droite de la liste : toucher ou glisser une lettre y fait sauter la liste. */
class SideIndex @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var letters: List<String> = emptyList()
        set(v) { field = v; visibility = if (v.size > 3) VISIBLE else GONE; invalidate() }

    /** Lettre touchée, null au lâcher. */
    var onLetter: ((String?) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        color = ContextCompat.getColor(ctx, CoreR.color.muted)
        isFakeBoldText = true
    }

    init {
        contentDescription = "Index alphabétique"
    }

    override fun onDraw(canvas: Canvas) {
        if (letters.isEmpty()) return
        val h = (height - paddingTop - paddingBottom).toFloat() / letters.size
        letters.forEachIndexed { i, l ->
            canvas.drawText(l, width / 2f, paddingTop + h * i + h / 2 + paint.textSize / 3, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val h = (height - paddingTop - paddingBottom).toFloat() / letters.size
                val i = ((e.y - paddingTop) / h).toInt().coerceIn(0, letters.size - 1)
                onLetter?.invoke(letters[i])
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onLetter?.invoke(null)
        }
        return true
    }
}
