package fr.suite.core.map

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Carte vectorielle (MapLibre, OpenGL) ou classique (images, osmdroid). La vectorielle est plus fine mais
 * lourde : sur les vieux pilotes graphiques (Adreno du Crosscall, Android 6) elle plante. Choix par défaut
 * de chaque app : classique sur les téléphones faibles.
 */
object MapMode {
    fun vectorByDefault(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return false
        if (am.isLowRamDevice) return false
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return mem.totalMem >= 3L * 1024 * 1024 * 1024
    }
}
