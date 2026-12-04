package fr.carte.data

/** Styles de la carte vectorielle : gris clair (positron) ou gris foncé (dark), selon le thème de la suite. */
object MapStyle {
    const val LIGHT = "https://tiles.openfreemap.org/styles/positron"
    const val DARK = "https://tiles.openfreemap.org/styles/dark"
    fun url(dark: Boolean) = if (dark) DARK else LIGHT
}
