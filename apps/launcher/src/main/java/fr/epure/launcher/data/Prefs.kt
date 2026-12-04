package fr.epure.launcher.data

import android.content.Context

/** Lecture / écriture de [LauncherState] dans les SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun load(): LauncherState = LauncherState().apply {
        decode(
            home = sp.getString(K_HOME, null),
            pending = sp.getString(K_PENDING, null),
            renames = sp.getString(K_RENAME, null),
            hidden = sp.getString(K_HIDDEN, null),
            legacyFavorites = sp.getString(K_LEGACY_FAV, null),
            folders = sp.getString(K_FOLDERS, null),
        )
        restoreColumns(sp.getInt(K_COLUMNS, 4).coerceIn(LauncherState.MIN_COLUMNS, LauncherState.MAX_COLUMNS))
        initialized = sp.getBoolean(K_INIT, false)
        largeIcons = sp.getBoolean(K_LARGE_ICONS, false)
        showLabels = sp.getBoolean(K_LABELS, true)
        backgroundColor = if (sp.contains(K_BG)) sp.getInt(K_BG, 0) or 0xFF000000.toInt() else null
        // Version sans tiroir : « Masquer » servait à retirer une app de l'accueil. Avec le tiroir revenu,
        // une app masquée n'apparaîtrait plus nulle part : au premier lancement, elles reviennent dans le tiroir.
        if (!sp.getBoolean(K_DRAWER, false)) {
            hidden.clear()
            sp.edit().putBoolean(K_DRAWER, true).remove(K_HIDDEN).apply()
        }
    }

    fun save(state: LauncherState) {
        val e = sp.edit()
            .putString(K_HOME, state.encodeHome())
            .putString(K_FOLDERS, state.encodeFolders())
            .putString(K_RENAME, state.encodeRenames())
            .putString(K_HIDDEN, state.encodeHidden())
            .putInt(K_COLUMNS, state.columns)
            .putBoolean(K_INIT, state.initialized)
            .putBoolean(K_LARGE_ICONS, state.largeIcons)
            .putBoolean(K_LABELS, state.showLabels)
            .remove(K_LEGACY_FAV)
        if (state.pending.isEmpty()) e.remove(K_PENDING) else e.putString(K_PENDING, state.encodePending())
        state.backgroundColor?.let { e.putInt(K_BG, it) } ?: e.remove(K_BG)
        e.apply()
    }

    private companion object {
        const val K_HOME = "home"
        /** Ancienne liste ordonnée des favoris, convertie en cases au premier chargement. */
        const val K_LEGACY_FAV = "favorites"
        /** Apps à poser sur l'accueil ; même clé que l'ancien dock, dont les apps y sont ainsi migrées. */
        const val K_PENDING = "dock"
        const val K_FOLDERS = "folders"
        const val K_RENAME = "renames"
        const val K_HIDDEN = "hidden"
        const val K_COLUMNS = "columns"
        const val K_INIT = "initialized"
        const val K_BG = "background"
        const val K_LARGE_ICONS = "large_icons"
        const val K_LABELS = "labels"
        /** Apps masquées de la version sans tiroir déjà rendues au tiroir. */
        const val K_DRAWER = "drawer_back"
    }
}
