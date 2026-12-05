package fr.epure.launcher.data

import android.content.ComponentName
import android.graphics.Bitmap

/** Une activité lançable, avec son icône déjà rendue à la taille d'affichage. */
class AppEntry(
    val component: ComponentName,
    val originalLabel: String,
    val icon: Bitmap,
    val isSystem: Boolean,
) {
    val key: String = component.flattenToString()
    val pkg: String get() = component.packageName

    /** Désinstallable depuis l'accueil : ni app système, ni app indispensable de la suite. */
    val uninstallable: Boolean get() = !isSystem && pkg !in PROTECTED

    companion object {
        /** Réglages et Store : sans eux, plus de thème ni de mises à jour pour la suite. */
        val PROTECTED = setOf("fr.reglages", "fr.store")
    }
}
