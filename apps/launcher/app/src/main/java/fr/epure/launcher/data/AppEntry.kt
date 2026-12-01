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
}
