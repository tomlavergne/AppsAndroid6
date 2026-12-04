package fr.reglages.data

/** Une app de la suite. */
data class SuiteApp(val pkg: String, val name: String)

/** Les apps de la suite et les rôles qu'elles peuvent tenir. Kotlin pur, testé sur JVM. */
object Suite {
    const val LAUNCHER = "fr.epure.launcher"
    const val MESSAGES = "fr.messages"
    const val PHONE = "fr.telephone"
    const val BROWSER = "fr.navigateur"
    const val STORE = "fr.store"
    const val SELF = "fr.reglages"

    val apps = listOf(
        SuiteApp(LAUNCHER, "Épure"),
        SuiteApp(MESSAGES, "Messages"),
        SuiteApp(PHONE, "Téléphone"),
        SuiteApp("fr.contacts", "Contacts"),
        SuiteApp("fr.musique", "Musique"),
        SuiteApp("fr.lecture", "Lecture"),
        SuiteApp("fr.seances", "Séances"),
        SuiteApp("fr.spotmarine", "Prévisions"),
        SuiteApp("fr.galerie", "Galerie"),
        SuiteApp("fr.calcul", "Calcul"),
        SuiteApp("fr.horloge", "Horloge"),
        SuiteApp(BROWSER, "Navigateur"),
        SuiteApp(STORE, "Store"),
        SuiteApp(SELF, "Réglages"),
    )

    fun name(pkg: String) = apps.firstOrNull { it.pkg == pkg }?.name

    /**
     * Résumé d'une ligne « app par défaut » : [current] = paquet par défaut actuel (null = aucun),
     * [currentLabel] = son nom affiché, [suite] = l'app de la suite qui peut tenir ce rôle.
     */
    fun defaultSummary(current: String?, currentLabel: String?, suite: SuiteApp): String = when {
        current == suite.pkg -> "${suite.name} ✓"
        current == null -> "Aucune : touche pour choisir ${suite.name}"
        else -> "Actuellement ${currentLabel ?: current} : touche pour choisir ${suite.name}"
    }
}
