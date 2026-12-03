package fr.store.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** Rond avec la lettre initiale de l'app quand son icône n'est pas encore connue (pas installée). */
class AvatarView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var letter = ""
    private var photo: Bitmap? = null

    fun set(name: String?, key: String, photo: Bitmap?, group: Int = 1) {
        this.photo = photo
        letter = when {
            group > 1 -> group.toString()
            name.isNullOrBlank() || !name.trim().first().isLetter() -> "#"
            else -> name.trim().first().uppercase()
        }
        fill.color = COLORS[(key.hashCode() and 0x7FFFFFFF) % COLORS.size]
        photoPaint.shader = photo?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        contentDescription = name
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        val p = photo
        if (p != null) {
            val scale = 2 * r / minOf(p.width, p.height)
            photoPaint.shader?.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(cx - p.width * scale / 2, cy - p.height * scale / 2)
            })
            canvas.drawCircle(cx, cy, r, photoPaint)
            return
        }
        canvas.drawCircle(cx, cy, r, fill)
        text.textSize = r * 0.9f
        canvas.drawText(letter, cx, cy - (text.descent() + text.ascent()) / 2, text)
    }

    private companion object {
        val COLORS = intArrayOf(
            0xFF9C4323.toInt(), 0xFF2E5DA8.toInt(), 0xFF1E6D3A.toInt(), 0xFF6750A4.toInt(),
            0xFF7A5900.toInt(), 0xFF9C3E5F.toInt(), 0xFF00687A.toInt(), 0xFF5D5F5F.toInt(),
        )
    }
}
