package fr.lecture.reader

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.lecture.R
import fr.suite.core.ui.R as CoreR
import fr.lecture.data.Highlight
import fr.lecture.data.Prefs

/** Polices proposées dans le panneau Affichage. */
object Fonts {
    val all = listOf(
        "book" to "Du livre",
        "literata" to "Literata",
        "serif" to "Serif",
        "sans" to "Sans serif",
        "mono" to "Chasse fixe",
    )

    /** Valeur CSS font-family, ou null pour garder celle du livre. */
    fun css(key: String): String? = when (key) {
        "literata" -> "'Literata', serif"
        "serif" -> "serif"
        "sans" -> "sans-serif"
        "mono" -> "monospace"
        else -> null
    }
}

/** Couleurs de surlignage, dans l'ordre des indices enregistrés. */
object Highlights {
    val colors = listOf(R.color.hl_yellow, R.color.hl_green, R.color.hl_blue, R.color.hl_pink)
    val names = listOf("Jaune", "Vert", "Bleu", "Rose")
}

/** Touches qui tournent les pages. */
object Keys {
    /** 1 = page suivante, -1 = précédente, 0 = touche sans effet dans le lecteur. */
    fun direction(prefs: Prefs, code: Int): Int = when {
        code in prefs.keysNext -> 1
        code in prefs.keysPrev -> -1
        prefs.volumeKeys && code == KeyEvent.KEYCODE_VOLUME_DOWN -> 1
        prefs.volumeKeys && code == KeyEvent.KEYCODE_VOLUME_UP -> -1
        code == KeyEvent.KEYCODE_PAGE_DOWN || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_SPACE -> 1
        code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_DPAD_LEFT -> -1
        else -> 0
    }

    fun label(code: Int): String = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
}

object Dialogs {
    fun editNote(ctx: Context, current: String, onSave: (String) -> Unit) {
        val input = EditText(ctx).apply {
            setText(current)
            setSelection(text.length)
            hint = "Ta note"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            maxLines = 8
        }
        val box = FrameLayout(ctx).apply {
            val p = dp(ctx, 20)
            setPadding(p, dp(ctx, 8), p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(if (current.isEmpty()) "Ajouter une note" else "Modifier la note")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ -> onSave(input.text.toString().trim()) }
            .show()
        input.requestFocus()
    }

    /** Surlignage touché : couleur, note, copie, suppression. */
    fun highlight(ctx: Context, h: Highlight, onColor: (Int) -> Unit, onNote: () -> Unit, onDelete: () -> Unit) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 24), dp(ctx, 8), dp(ctx, 24), 0)
        }
        box.addView(TextView(ctx).apply {
            text = "« ${h.text.take(300)}${if (h.text.length > 300) "…" else ""} »"
            setTextAppearance(R.style.L_Secondary)
        })
        if (h.note.isNotEmpty()) box.addView(TextView(ctx).apply {
            text = h.note
            setTextAppearance(R.style.L_Primary)
            setPadding(0, dp(ctx, 12), 0, 0)
        })
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 16), 0, 0)
        }
        box.addView(row)
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(box)
            .setNeutralButton("Supprimer") { _, _ -> onDelete() }
            .setNegativeButton("Copier") { _, _ ->
                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Extrait", h.text))
            }
            .setPositiveButton(if (h.note.isEmpty()) "Note" else "Modifier la note") { _, _ -> onNote() }
            .create()
        Highlights.colors.forEachIndexed { i, res ->
            val size = dp(ctx, 36)
            row.addView(View(ctx).apply {
                contentDescription = Highlights.names[i]
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ContextCompat.getColor(ctx, res))
                    if (i == h.color) setStroke(dp(ctx, 3), ContextCompat.getColor(ctx, CoreR.color.on_bg))
                }
                foreground = ContextCompat.getDrawable(ctx, android.R.drawable.list_selector_background)
                setOnClickListener { dialog.dismiss(); if (i != h.color) onColor(i) }
            }, LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(ctx, 16) })
        }
        dialog.show()
    }

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
}
