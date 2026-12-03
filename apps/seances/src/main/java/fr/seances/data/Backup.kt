package fr.seances.data

import org.json.JSONArray
import org.json.JSONObject

/** Sauvegarde JSON complète : exercices, programmes et séances terminées (pour changer de téléphone). */
object Backup {
    class Data(val exercises: List<Exercise>, val routines: List<Routine>, val workouts: List<Pair<Workout, List<WSet>>>)

    fun toJson(d: Data, savedAt: Long): String = JSONObject().apply {
        put("format", "seances-backup")
        put("version", 1)
        put("savedAt", savedAt)
        put("exercises", JSONArray().apply {
            d.exercises.forEach { e ->
                put(JSONObject().put("id", e.id).put("name", e.name).put("muscle", e.muscle).put("type", e.type.name)
                    .put("rest", e.rest).put("seconds", e.seconds).put("perSide", e.perSide).put("custom", e.custom).put("hidden", e.hidden))
            }
        })
        put("routines", JSONArray().apply {
            d.routines.forEach { r ->
                put(JSONObject().put("id", r.id).put("name", r.name).put("position", r.position).put("items", JSONArray().apply {
                    r.items.forEach { put(JSONObject().put("exercise", it.exercise).put("sets", it.sets).put("target", it.target)) }
                }))
            }
        })
        put("workouts", JSONArray().apply {
            d.workouts.forEach { (w, sets) ->
                put(JSONObject().put("id", w.id).put("name", w.name).put("routine", w.routine ?: JSONObject.NULL)
                    .put("started", w.started).put("ended", w.ended).put("note", w.note).put("sets", JSONArray().apply {
                        sets.forEach { s ->
                            put(JSONObject().put("exercise", s.exercise).put("order", s.order).put("index", s.index).put("weight", s.weight)
                                .put("reps", s.reps).put("seconds", s.seconds).put("warmup", s.warmup).put("done", s.done))
                        }
                    }))
            }
        })
    }.toString(1)

    fun fromJson(json: String): Data {
        val o = JSONObject(json)
        require(o.optString("format") == "seances-backup") { "Ce fichier n'est pas une sauvegarde de Séances." }
        fun arr(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
        return Data(
            exercises = arr(o.optJSONArray("exercises")).map {
                Exercise(it.getLong("id"), it.getString("name"), it.getString("muscle"), ExType.of(it.optString("type")),
                    it.optInt("rest"), it.optInt("seconds"), it.optBoolean("perSide"), it.optBoolean("custom"), it.optBoolean("hidden"))
            },
            routines = arr(o.optJSONArray("routines")).map { r ->
                Routine(r.getLong("id"), r.getString("name"), r.optInt("position"),
                    arr(r.optJSONArray("items")).map { RoutineItem(it.getLong("exercise"), it.optInt("sets", 3), it.optInt("target")) })
            },
            workouts = arr(o.optJSONArray("workouts")).map { w ->
                val id = w.getLong("id")
                Workout(id, w.optString("name"), if (w.isNull("routine")) null else w.getLong("routine"),
                    w.getLong("started"), w.optLong("ended"), w.optString("note")) to
                    arr(w.optJSONArray("sets")).map { s ->
                        WSet(0, id, s.getLong("exercise"), s.optInt("order"), s.optInt("index"), s.optDouble("weight", 0.0),
                            s.optInt("reps"), s.optInt("seconds"), s.optBoolean("warmup"), s.optBoolean("done", true))
                    }
            },
        )
    }
}
