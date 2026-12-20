package fr.reglages.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import fr.reglages.R
import fr.reglages.ui.ThemePickerActivity
import java.io.File

/**
 * Thème de tout le téléphone sur Android épuré (Android 6 modifié) : le module système
 * « epure » fournit /system/bin/epure-theme, qui change les surcouches de couleurs d'Android
 * (volet, Paramètres, fenêtres) puis relance l'interface. Ailleurs, rien de tout cela n'existe
 * et [available] vaut false.
 */
object SystemTheme {
    private const val TOOL = "/system/bin/epure-theme"

    /** Action de la tuile du volet (réglage Android sysui_qs_tiles : « intent(…) »). */
    const val TILE_ACTION = "fr.reglages.action.QS_THEME"

    fun available() = File(TOOL).exists()

    /** Arguments d'epure-theme pour un thème de la suite (Kotlin pur, testé). */
    fun args(dark: Boolean, accent: String) = listOf(if (dark) "sombre" else "clair", accent)

    /**
     * Applique le thème au téléphone (accès root accordé à Réglages seul par le module). Bloquant :
     * à appeler hors du fil principal. L'interface redémarre aussitôt après (~20 s).
     */
    fun apply(dark: Boolean, accent: String): Boolean = runCatching {
        val p = ProcessBuilder("su", "-c", (listOf(TOOL) + args(dark, accent)).joinToString(" "))
            .redirectErrorStream(true).start()
        p.inputStream.readBytes()
        p.waitFor() == 0
    }.getOrDefault(false)

    /**
     * Publie la tuile « Thème » du volet d'Android 6. Diffusion persistante (« sticky ») : le volet
     * la reçoit même s'il démarre après. À refaire après chaque démarrage et chaque changement.
     */
    @Suppress("DEPRECATION")
    fun publishTile(ctx: Context) {
        if (!available()) return
        val store = ThemeStore(ctx)
        val dark = store.isDark()
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, ThemePickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val label = if (dark) "Thème sombre" else "Thème clair"
        ctx.sendStickyBroadcast(
            Intent(TILE_ACTION)
                .putExtra("visible", true)
                .putExtra("label", label)
                .putExtra("contentDescription", label)
                .putExtra("iconPackage", ctx.packageName)
                // Le volet ne recolore pas les icônes : blanche sur volet sombre, foncée sur clair.
                .putExtra("iconId", if (dark) R.drawable.ic_tile_theme else R.drawable.ic_tile_theme_dark)
                .putExtra("onClick", open)
                .putExtra("onLongClick", open),
        )
    }

}
