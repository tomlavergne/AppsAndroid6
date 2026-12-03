package fr.store.data

import android.content.Context
import fr.store.BuildConfig
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Indice dans ThemeMode : 0 = sombre, 1 = clair, 2 = système. */
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()

    var accent: String
        get() = sp.getString("accent", "white")!!
        set(v) = sp.edit().putString("accent", v).apply()

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })

    /** Catalog.STABLE ou Catalog.BETA. */
    var channel: String
        get() = sp.getString("channel", Catalog.STABLE)!!
        set(v) = sp.edit().putString("channel", v).apply()

    var daily: Boolean
        get() = sp.getBoolean("daily", true)
        set(v) = sp.edit().putBoolean("daily", v).apply()

    /** Mises à jour installées seules (Store installé en app système uniquement). */
    var autoInstall: Boolean
        get() = sp.getBoolean("auto_install", true)
        set(v) = sp.edit().putBoolean("auto_install", v).apply()

    /** Vérification et installation automatiques seulement en Wi-Fi. */
    var wifiOnly: Boolean
        get() = sp.getBoolean("wifi_only", true)
        set(v) = sp.edit().putBoolean("wifi_only", v).apply()

    /** Adresse du catalogue ; vide = celle intégrée à l'app. */
    var catalogUrl: String
        get() = sp.getString("catalog_url", "")!!
        set(v) = sp.edit().putString("catalog_url", v.trim()).apply()

    val catalog get() = catalogUrl.ifBlank { BuildConfig.CATALOG_URL }

    /** Envoi des rapports de plantage accepté (refusé par défaut). */
    var crashConsent: Boolean
        get() = sp.getBoolean("crash_consent", false)
        set(v) = sp.edit().putBoolean("crash_consent", v).apply()

    /** La question sur les rapports a été posée une fois. */
    var crashAsked: Boolean
        get() = sp.getBoolean("crash_asked", false)
        set(v) = sp.edit().putBoolean("crash_asked", v).apply()

    /** Dernière vérification réussie (ms). */
    var lastCheck: Long
        get() = sp.getLong("last_check", 0)
        set(v) = sp.edit().putLong("last_check", v).apply()

    /** Mises à jour déjà signalées (« paquet:version,… ») : pas de nouvelle alerte pour les mêmes. */
    var notified: String
        get() = sp.getString("notified", "")!!
        set(v) = sp.edit().putString("notified", v).apply()
}
