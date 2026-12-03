package fr.seances.data

import org.json.JSONArray

/** Bibliothèque préremplie (assets/exercices.json) : chargée une fois, à la création de la base. */
object Library {
    fun parse(json: String): List<Exercise> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Exercise(
                id = 0,
                name = o.getString("n"),
                muscle = o.getString("m"),
                type = ExType.of(o.getString("t")),
                rest = o.optInt("r", 0),
                seconds = o.optInt("d", 0),
                perSide = o.optBoolean("s", false),
            )
        }
    }

    /** Ordre d'affichage des groupes musculaires. */
    val MUSCLES = listOf(
        "Pectoraux", "Dos", "Épaules", "Biceps", "Triceps", "Avant-bras", "Quadriceps", "Ischio-jambiers",
        "Fessiers", "Mollets", "Abdominaux", "Cardio", "Étirements",
    )

    fun muscleRank(m: String) = MUSCLES.indexOf(m).let { if (it < 0) MUSCLES.size else it }
}
