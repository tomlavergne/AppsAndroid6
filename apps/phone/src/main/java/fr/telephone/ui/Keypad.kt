package fr.telephone.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.LinearLayout
import android.widget.TextView

/** Pavé 0-9 * # avec les lettres sous les chiffres ; servi au clavier et à l'écran d'appel (DTMF). */
object Keypad {
    private val KEYS = listOf(
        "1" to "", "2" to "ABC", "3" to "DEF",
        "4" to "GHI", "5" to "JKL", "6" to "MNO",
        "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
        "*" to "", "0" to "+", "#" to "",
    )

    /**
     * Remplit [into] (vertical) de 4 rangées de 3 touches. [onLong] : appui long, true s'il est traité
     * (0 → +, 1 → messagerie vocale).
     */
    fun build(into: LinearLayout, textColor: Int, subColor: Int, keyHeightDp: Int = 64, onKey: (Char) -> Unit, onLong: (Char) -> Boolean = { false }) {
        val ctx = into.context
        into.removeAllViews()
        val h = dp(ctx, keyHeightDp)
        val ripple = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId
        KEYS.chunked(3).forEach { row ->
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { (digit, letters) ->
                val key = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundResource(ripple)
                    isClickable = true
                    isFocusable = true
                    contentDescription = when (digit) { "*" -> "étoile"; "#" -> "dièse"; else -> digit }
                    addView(TextView(ctx).apply {
                        text = digit; setTextColor(textColor); setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f); gravity = Gravity.CENTER
                        importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    addView(TextView(ctx).apply {
                        text = if (digit == "1") "␣" else letters
                        if (digit == "1") alpha = 0f
                        setTextColor(subColor); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); gravity = Gravity.CENTER
                        letterSpacing = 0.1f
                        importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    setOnClickListener { v ->
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onKey(digit[0])
                    }
                    setOnLongClickListener { onLong(digit[0]) }
                }
                line.addView(key, LinearLayout.LayoutParams(0, h, 1f))
            }
            into.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
}
