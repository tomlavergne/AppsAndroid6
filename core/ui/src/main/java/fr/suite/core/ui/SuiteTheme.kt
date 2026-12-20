package fr.suite.core.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import java.util.WeakHashMap

/**
 * Thème et couleur d'accent de toute la suite, réglés à un seul endroit :
 *  - sur Android épuré : le thème du téléphone (volet, Paramètres › Affichage › Thème), publié
 *    dans le réglage global d'Android « epure_theme » (« sombre white », « clair cyan »…) ;
 *  - ailleurs : l'app Réglages (fr.reglages), par un fournisseur protégé par fr.suite.permission.SUITE.
 * Sans l'un ni l'autre, ou tant que rien n'est choisi : sombre et blanc.
 */
object SuiteTheme {
    const val SETTINGS_APP = "fr.reglages"
    const val AUTHORITY = "fr.reglages.theme"
    val URI: Uri by lazy { Uri.parse("content://$AUTHORITY/theme") }
    const val COL_MODE = "mode"
    const val COL_ACCENT = "accent"
    const val PERMISSION = "fr.suite.permission.SUITE"

    /** Libellés des ThemeMode, dans l'ordre (0 = sombre, 1 = clair, 2 = système). */
    val MODES = arrayOf("Sombre", "Clair", "Selon le système")

    val DEFAULT_MODE = ThemeMode.DARK.ordinal
    const val DEFAULT_ACCENT = "white"

    /** [mode] : indice dans ThemeMode ; [accent] : clé d'Accent. */
    data class Values(val mode: Int, val accent: String)

    val DEFAULT = Values(DEFAULT_MODE, DEFAULT_ACCENT)

    /** Valeurs reçues, ramenées aux défauts si absentes ou inconnues. Kotlin pur, testé. */
    fun sanitize(mode: Int?, accent: String?) = Values(
        mode?.takeIf { it in ThemeMode.entries.indices } ?: DEFAULT_MODE,
        accent?.takeIf { k -> Accent.all.any { it.key == k } } ?: DEFAULT_ACCENT,
    )

    /** Réglage global d'Android épuré, écrit par epure-theme. */
    const val SYSTEM_KEY = "epure_theme"

    /** « sombre white » / « clair cyan » → valeurs ; null si absent ou illisible. Kotlin pur, testé. */
    fun fromSystem(v: String?): Values? {
        val p = v?.trim()?.split(Regex("\\s+")) ?: return null
        if (p.size != 2) return null
        val mode = when (p[0]) { "sombre" -> ThemeMode.DARK; "clair" -> ThemeMode.LIGHT; else -> return null }
        if (Accent.all.none { it.key == p[1] }) return null
        return Values(mode.ordinal, p[1])
    }

    @Volatile private var cache: Values? = null
    @Volatile private var observing = false

    /** Valeurs publiées par Réglages (en cache, rafraîchi quand elles changent). */
    fun read(ctx: Context): Values {
        cache?.let { return it }
        val app = ctx.applicationContext
        observe(app)
        runCatching { Settings.Global.getString(app.contentResolver, SYSTEM_KEY) }.getOrNull()
            ?.let(::fromSystem)?.let { cache = it; return it }
        val v = runCatching {
            app.contentResolver.query(URI, null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use DEFAULT
                val mi = c.getColumnIndexOrThrow(COL_MODE)
                sanitize(if (c.isNull(mi)) null else c.getInt(mi), c.getString(c.getColumnIndexOrThrow(COL_ACCENT)))
            }
        }.getOrNull() ?: DEFAULT
        cache = v
        return v
    }

    /** À appeler par Réglages après un changement, pour ne pas attendre l'observateur. */
    fun invalidate() { cache = null }

    private fun observe(ctx: Context) {
        if (observing) return
        val reset = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { cache = null }
        }
        runCatching { ctx.contentResolver.registerContentObserver(Settings.Global.getUriFor(SYSTEM_KEY), false, reset) }
        observing = runCatching { ctx.contentResolver.registerContentObserver(URI, false, reset) }.isSuccess
    }

    fun mode(ctx: Context): Int = read(ctx).mode
    fun themeMode(ctx: Context): ThemeMode = ThemeMode.entries[mode(ctx)]
    fun accent(ctx: Context): String = read(ctx).accent

    /** Applique le thème clair/sombre de la suite au processus. */
    fun applyMode(ctx: Context) = Theme.apply(themeMode(ctx))

    /**
     * Applique la couleur d'accent à chaque écran à sa création, et
     * suit les changements faits dans Réglages pendant que l'app tourne : au retour sur un écran,
     * le thème est réappliqué ([reapply]) et l'écran recréé si la couleur a changé.
     */
    fun follow(app: Application, reapply: () -> Unit = { applyMode(app) }) {
        val seen = WeakHashMap<Activity, Values>()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {
                val v = read(a)
                seen[a] = v
                // Couleur d'accent sur chaque écran, même ceux qui ne l'appliquent pas eux-mêmes
                // (appelé pendant super.onCreate, avant que les vues soient créées).
                a.theme.applyStyle(Accent.of(v.accent).style, true)
            }
            override fun onActivityResumed(a: Activity) {
                val now = read(a)
                val before = seen[a] ?: return
                if (now == before) return
                seen[a] = now
                val night = AppCompatDelegate.getDefaultNightMode()
                reapply()
                // Changement clair/sombre : AppCompat recrée déjà les écrans. Sinon, la couleur seule.
                if (AppCompatDelegate.getDefaultNightMode() == night && now.accent != before.accent) a.recreate()
            }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) { seen.remove(a) }
        })
    }
}
