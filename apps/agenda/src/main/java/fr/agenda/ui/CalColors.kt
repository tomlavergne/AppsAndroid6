package fr.agenda.ui

/** Couleurs proposées pour les agendas (fixes : elles sont enregistrées dans le calendrier d'Android). */
object CalColors {
    val ALL = listOf(
        0xFF3F7FE0.toInt() to "Bleu",
        0xFF33B679.toInt() to "Vert",
        0xFFF4511E.toInt() to "Corail",
        0xFF8E24AA.toInt() to "Violet",
        0xFFF6BF26.toInt() to "Jaune",
        0xFFE67C73.toInt() to "Rose",
        0xFF039BE5.toInt() to "Cyan",
        0xFF616161.toInt() to "Gris",
    )
    val DEFAULT = ALL[0].first

    /** Couleur suivante, différente de celles déjà prises si possible. */
    fun next(used: Collection<Int>) = ALL.map { it.first }.firstOrNull { it !in used } ?: DEFAULT
}
