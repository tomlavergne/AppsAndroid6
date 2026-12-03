package fr.epure.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.provider.Telephony
import androidx.core.graphics.createBitmap
import fr.epure.launcher.R

/**
 * Liste des apps installées (via LauncherApps), icônes rendues une fois pour toutes
 * en bitmap à la taille d'affichage. Appelé hors du fil principal.
 */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val density = context.resources.displayMetrics.densityDpi

    /**
     * Toutes les activités lançables, triées par nom d'origine, sans ce launcher ; icônes de [iconPx]
     * pixels. Avec Réglages (la suite), les Paramètres d'Android disparaissent : on les ouvre depuis Réglages.
     */
    fun loadAll(iconPx: Int): List<AppEntry> {
        val self = context.packageName
        val activities = launcherApps.getActivityList(null, Process.myUserHandle())
        val hasSettings = activities.any { it.componentName.packageName == SUITE_SETTINGS }
        return activities
            .asSequence()
            .filter { it.componentName.packageName != self }
            .filter { !(hasSettings && it.componentName.packageName == ANDROID_SETTINGS) }
            .map { info ->
                AppEntry(
                    component = info.componentName,
                    originalLabel = info.label?.toString()?.trim().orEmpty().ifEmpty { info.componentName.packageName },
                    icon = render(iconOverride(info.componentName.packageName) ?: info.getBadgedIcon(density), iconPx),
                    isSystem = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                )
            }
            .sortedBy { it.originalLabel.lowercase() }
            .toList()
    }

    /** Icône redessinée dans le style des autres apps (disque noir, motif blanc), ou null. */
    private fun iconOverride(pkg: String) = ICON_OVERRIDES[pkg]?.let { context.getDrawable(it) }

    private fun render(d: android.graphics.drawable.Drawable, iconPx: Int): Bitmap {
        val bmp = createBitmap(iconPx, iconPx)
        d.setBounds(0, 0, iconPx, iconPx)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Apps posées sur l'accueil au premier lancement : téléphone, messages, appareil photo, navigateur (apps par défaut). */
    fun defaultApps(apps: List<AppEntry>): List<String> {
        val pm = context.packageManager
        fun pkgFor(intent: Intent): String? {
            val r = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            // « android » = sélecteur : pas d'app par défaut, on prend la première capable.
            return if (r != null && r != "android") r
            else pm.queryIntentActivities(intent, 0).firstOrNull()?.activityInfo?.packageName
        }
        val sms = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
            ?: pkgFor(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        val pkgs = listOf(
            pkgFor(Intent(Intent.ACTION_DIAL)),
            sms,
            pkgFor(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            pkgFor(Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))),
        )
        return pkgs.mapNotNull { p -> p?.let { apps.firstOrNull { a -> a.pkg == it }?.key } }.distinct()
    }

    companion object {
        /** App Réglages de la suite, qui remplace les Paramètres d'Android dans Épure. */
        const val SUITE_SETTINGS = "fr.reglages"
        const val ANDROID_SETTINGS = "com.android.settings"

        /** Paquet → icône de remplacement. */
        private val ICON_OVERRIDES = mapOf(
            "com.whatsapp" to R.drawable.icon_whatsapp,
            ANDROID_SETTINGS to R.drawable.icon_settings,
            SUITE_SETTINGS to R.drawable.icon_settings,
            "org.codeaurora.snapcam" to R.drawable.icon_camera, // appareil photo du Trekker-M1 Core
            "com.android.camera2" to R.drawable.icon_camera, // appareil photo AOSP
        )
    }
}
