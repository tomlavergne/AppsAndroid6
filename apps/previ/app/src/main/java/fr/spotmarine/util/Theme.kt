package fr.spotmarine.util

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

/** Apparence de l'app. SYSTEM suit le réglage d'Android (10+) ; sur Android 6–9, c'est le mode clair. */
enum class ThemeMode(val night: Int) {
    DARK(AppCompatDelegate.MODE_NIGHT_YES),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
}

object Theme {
    fun apply(mode: ThemeMode) = AppCompatDelegate.setDefaultNightMode(mode.night)

    fun isDark(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
