package fr.photo.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)
    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    var ratio: Ratio
        get() = runCatching { Ratio.valueOf(sp.getString("ratio", null)!!) }.getOrDefault(Ratio.R4_3)
        set(v) = sp.edit().putString("ratio", v.name).apply()

    var flash: Flash
        get() = runCatching { Flash.valueOf(sp.getString("flash", null)!!) }.getOrDefault(Flash.AUTO)
        set(v) = sp.edit().putString("flash", v.name).apply()

    var timer: Int
        get() = sp.getInt("timer", 0)
        set(v) = sp.edit().putInt("timer", v).apply()

    /** Caméra avant. */
    var front: Boolean
        get() = sp.getBoolean("front", false)
        set(v) = sp.edit().putBoolean("front", v).apply()

    /** Qualité maximale (plus lent) ou standard (plus rapide, fichiers plus légers). */
    var maxQuality: Boolean
        get() = sp.getBoolean("max_quality", true)
        set(v) = sp.edit().putBoolean("max_quality", v).apply()

    /** Définition des vidéos : 720, 1080, ou 0 = la meilleure disponible. */
    var videoHeight: Int
        get() = sp.getInt("video_height", 1080)
        set(v) = sp.edit().putInt("video_height", v).apply()

    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(v) = sp.edit().putBoolean("sound", v).apply()

    var volumeKeys: Boolean
        get() = sp.getBoolean("volume_keys", true)
        set(v) = sp.edit().putBoolean("volume_keys", v).apply()

    /** Dernière photo ou vidéo prise (vignette vers la Galerie). */
    var lastUri: String?
        get() = sp.getString("last_uri", null)
        set(v) = sp.edit().putString("last_uri", v).apply()

    var lastVideo: Boolean
        get() = sp.getBoolean("last_video", false)
        set(v) = sp.edit().putBoolean("last_video", v).apply()
}
