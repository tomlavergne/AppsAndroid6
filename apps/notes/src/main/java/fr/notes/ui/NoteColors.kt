package fr.notes.ui

import android.content.Context
import androidx.core.content.ContextCompat
import fr.suite.core.ui.R as UiR

/**
 * Couleurs des notes : les teintes douces (« container ») des 8 accents de la suite,
 * qui suivent le mode clair ou sombre. Clé vide = aucune couleur.
 */
object NoteColors {
    class C(val key: String, val label: String, private val bg: Int, private val fg: Int) {
        fun bg(ctx: Context) = ContextCompat.getColor(ctx, bg)
        fun fg(ctx: Context) = ContextCompat.getColor(ctx, fg)
    }

    val none = C("", "Aucune", UiR.color.bg, UiR.color.on_bg)

    val all = listOf(
        none,
        C("white", "Gris", UiR.color.accent_white_pc, UiR.color.accent_white_opc),
        C("coral", "Corail", UiR.color.accent_coral_pc, UiR.color.accent_coral_opc),
        C("yellow", "Jaune", UiR.color.accent_yellow_pc, UiR.color.accent_yellow_opc),
        C("green", "Vert", UiR.color.accent_green_pc, UiR.color.accent_green_opc),
        C("cyan", "Cyan", UiR.color.accent_cyan_pc, UiR.color.accent_cyan_opc),
        C("blue", "Bleu", UiR.color.accent_blue_pc, UiR.color.accent_blue_opc),
        C("purple", "Violet", UiR.color.accent_purple_pc, UiR.color.accent_purple_opc),
        C("pink", "Rose", UiR.color.accent_pink_pc, UiR.color.accent_pink_opc),
    )

    fun of(key: String) = all.firstOrNull { it.key == key } ?: none

}
