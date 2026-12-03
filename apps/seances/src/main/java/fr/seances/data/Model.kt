package fr.seances.data

/** Type d'exercice : ce qu'on note pour chaque série. */
enum class ExType(val label: String) {
    /** Charge (kg) × répétitions. */
    WEIGHT("Charge"),
    /** Répétitions, avec lest (+ kg) ou assistance (− kg) facultatifs. */
    BODYWEIGHT("Poids du corps"),
    /** Temps (gainage, cardio). */
    DURATION("Durée"),
    /** Temps de maintien, guidé ; éventuellement de chaque côté. */
    STRETCH("Étirement");

    val timed get() = this == DURATION || this == STRETCH

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: WEIGHT
    }
}

data class Exercise(
    val id: Long,
    val name: String,
    val muscle: String,
    val type: ExType,
    /** Repos après une série, en secondes (0 = réglage par défaut). */
    val rest: Int = 0,
    /** Durée proposée pour une série chronométrée, en secondes. */
    val seconds: Int = 0,
    /** Étirement à faire d'un côté puis de l'autre. */
    val perSide: Boolean = false,
    val custom: Boolean = false,
    val hidden: Boolean = false,
)

data class Routine(val id: Long, val name: String, val position: Int, val items: List<RoutineItem>)

/** Exercice d'un programme : nombre de séries et cible (répétitions, ou secondes pour un exercice chronométré). */
data class RoutineItem(val exercise: Long, val sets: Int, val target: Int)

data class Workout(
    val id: Long,
    val name: String,
    val routine: Long?,
    val started: Long,
    /** 0 tant que la séance est en cours. */
    val ended: Long,
    val note: String,
) {
    val running get() = ended == 0L
}

/** Une série. [order] range les exercices dans la séance, [index] les séries d'un exercice. */
data class WSet(
    val id: Long,
    val workout: Long,
    val exercise: Long,
    val order: Int,
    val index: Int,
    val weight: Double,
    val reps: Int,
    val seconds: Int,
    val warmup: Boolean,
    val done: Boolean,
)

/** Série validée d'un exercice, avec la date de sa séance (historique, records, courbes). */
data class DoneSet(val workout: Long, val date: Long, val weight: Double, val reps: Int, val seconds: Int)
