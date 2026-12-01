package fr.suite.core.ui

import android.content.Context
import com.google.android.material.color.MaterialColors
import fr.suite.core.ui.R

/** Couleur d'accent de l'interface ; « Blanc » (noir en thème clair) par défaut. */
class Accent(val key: String, val label: String, val style: Int, val color: Int) {
    companion object {
        val all = listOf(
        Accent("white", "Blanc", R.style.Accent_White, R.color.accent_white_p),
        Accent("coral", "Corail", R.style.Accent_Coral, R.color.accent_coral_p),
        Accent("blue", "Bleu", R.style.Accent_Blue, R.color.accent_blue_p),
        Accent("green", "Vert", R.style.Accent_Green, R.color.accent_green_p),
        Accent("purple", "Violet", R.style.Accent_Purple, R.color.accent_purple_p),
        Accent("yellow", "Jaune", R.style.Accent_Yellow, R.color.accent_yellow_p),
        Accent("pink", "Rose", R.style.Accent_Pink, R.color.accent_pink_p),
        Accent("cyan", "Cyan", R.style.Accent_Cyan, R.color.accent_cyan_p),
        )

        fun of(key: String) = all.firstOrNull { it.key == key } ?: all.first()

        /** Couleur d'accent du thème courant. */
        fun primary(ctx: Context) = MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorPrimary, 0)
    }
}
