package fr.telephone.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object Dialogs {
    /** Champ texte dans une boîte de dialogue. */
    fun input(ctx: Context, title: String, initial: String, multiline: Boolean, ok: String, onOk: (String) -> Unit) {
        val d = ctx.resources.displayMetrics.density
        val field = EditText(ctx).apply {
            setText(initial)
            setSelection(initial.length)
            inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            else InputType.TYPE_CLASS_PHONE
        }
        val box = FrameLayout(ctx).apply { setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0); addView(field) }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton(ok) { _, _ -> onOk(field.text.toString()) }
            .show()
        field.requestFocus()
    }
}
