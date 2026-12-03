package fr.seances.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Données de l'app dans SQLite `seances.db`. Méthodes bloquantes : à appeler hors du fil
 * principal. [exercises], [routines] et [workouts] sont republiés après chaque changement.
 */
class Store(private val ctx: Context) {
    private val db = Db(ctx).writableDatabase

    private val _exercises = MutableStateFlow<List<Exercise>>(emptyList())
    /** Tous les exercices, masqués compris. */
    val exercises: StateFlow<List<Exercise>> = _exercises
    private val _routines = MutableStateFlow<List<Routine>>(emptyList())
    val routines: StateFlow<List<Routine>> = _routines
    private val _workouts = MutableStateFlow<List<Workout>?>(null)
    /** Toutes les séances, la plus récente en premier ; null avant le premier chargement. */
    val workouts: StateFlow<List<Workout>?> = _workouts

    fun reloadAll() {
        reloadExercises(); reloadRoutines(); reloadWorkouts()
    }

    // ---------------------------------------------------------------- exercices

    private fun reloadExercises() {
        _exercises.value = db.rawQuery("SELECT * FROM exercise ORDER BY name COLLATE NOCASE", null).use { c ->
            buildList { while (c.moveToNext()) add(c.exercise()) }
        }
    }

    private fun Cursor.exercise() = Exercise(
        id = long("id"), name = str("name"), muscle = str("muscle"), type = ExType.of(str("type")),
        rest = int("rest"), seconds = int("seconds"), perSide = int("per_side") == 1,
        custom = int("custom") == 1, hidden = int("hidden") == 1,
    )

    fun exercise(id: Long): Exercise? = _exercises.value.firstOrNull { it.id == id }
        ?: db.rawQuery("SELECT * FROM exercise WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.exercise() else null }

    fun saveExercise(e: Exercise): Long {
        val v = ContentValues().apply {
            put("name", e.name); put("muscle", e.muscle); put("type", e.type.name); put("rest", e.rest)
            put("seconds", e.seconds); put("per_side", if (e.perSide) 1 else 0); put("custom", if (e.custom) 1 else 0)
            put("hidden", if (e.hidden) 1 else 0)
        }
        val id = if (e.id > 0) { db.update("exercise", v, "id=?", arrayOf(e.id.toString())); e.id } else db.insert("exercise", null, v)
        reloadExercises()
        return id
    }

    fun hasHistory(exercise: Long): Boolean =
        db.rawQuery("SELECT 1 FROM workout_set WHERE exercise=? LIMIT 1", arrayOf(exercise.toString())).use { it.moveToFirst() }

    /** Supprime un exercice sans historique (sinon on le masque), et le retire des programmes. */
    fun deleteExercise(id: Long) {
        db.delete("routine_item", "exercise=?", arrayOf(id.toString()))
        db.delete("exercise", "id=?", arrayOf(id.toString()))
        reloadExercises(); reloadRoutines()
    }

    fun unhideAll() {
        db.update("exercise", ContentValues().apply { put("hidden", 0) }, "hidden=1", null)
        reloadExercises()
    }

    // ---------------------------------------------------------------- programmes

    private fun reloadRoutines() {
        val items = db.rawQuery("SELECT routine, exercise, sets, target FROM routine_item ORDER BY routine, position", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to RoutineItem(c.getLong(1), c.getInt(2), c.getInt(3))) }
        }.groupBy({ it.first }, { it.second })
        _routines.value = db.rawQuery("SELECT id, name, position FROM routine ORDER BY position, id", null).use { c ->
            buildList { while (c.moveToNext()) add(Routine(c.getLong(0), c.getString(1), c.getInt(2), items[c.getLong(0)].orEmpty())) }
        }
    }

    fun saveRoutine(id: Long, name: String, items: List<RoutineItem>): Long = tx {
        val rid = if (id > 0) {
            db.update("routine", ContentValues().apply { put("name", name) }, "id=?", arrayOf(id.toString())); id
        } else {
            val pos = db.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM routine", null).use { it.moveToFirst(); it.getInt(0) }
            db.insert("routine", null, ContentValues().apply { put("name", name); put("position", pos) })
        }
        db.delete("routine_item", "routine=?", arrayOf(rid.toString()))
        items.forEachIndexed { i, it ->
            db.insert("routine_item", null, ContentValues().apply {
                put("routine", rid); put("exercise", it.exercise); put("position", i); put("sets", it.sets); put("target", it.target)
            })
        }
        rid
    }.also { reloadRoutines() }

    fun deleteRoutine(id: Long) {
        tx {
            db.delete("routine_item", "routine=?", arrayOf(id.toString()))
            db.delete("routine", "id=?", arrayOf(id.toString()))
        }
        reloadRoutines()
    }

    fun moveRoutine(id: Long, dir: Int) {
        val list = _routines.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + dir
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        tx { list.forEachIndexed { k, r -> db.update("routine", ContentValues().apply { put("position", k) }, "id=?", arrayOf(r.id.toString())) } }
        reloadRoutines()
    }

    // ---------------------------------------------------------------- séances

    private fun reloadWorkouts() {
        _workouts.value = db.rawQuery("SELECT * FROM workout ORDER BY started DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.workout()) }
        }
    }

    private fun Cursor.workout() = Workout(
        id = long("id"), name = str("name"), routine = getColumnIndexOrThrow("routine").let { if (isNull(it)) null else getLong(it) },
        started = long("started"), ended = long("ended"), note = str("note"),
    )

    fun workout(id: Long): Workout? =
        db.rawQuery("SELECT * FROM workout WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.workout() else null }

    fun runningWorkout(): Workout? =
        db.rawQuery("SELECT * FROM workout WHERE ended=0 ORDER BY started DESC LIMIT 1", null).use { if (it.moveToFirst()) it.workout() else null }

    /** Démarre une séance, vide ou d'après un programme ; les séries sont préremplies avec la dernière fois. */
    fun startWorkout(routine: Routine?): Long {
        val id = tx {
            val wid = db.insert("workout", null, ContentValues().apply {
                put("name", routine?.name ?: "Séance libre"); routine?.let { put("routine", it.id) }
                put("started", System.currentTimeMillis()); put("ended", 0); put("note", "")
            })
            routine?.items?.forEachIndexed { order, item -> insertSets(wid, item.exercise, order, item.sets, item.target) }
            wid
        }
        reloadWorkouts()
        return id
    }

    /** Recommence une séance passée : mêmes exercices, mêmes séries. */
    fun repeatWorkout(from: Long): Long {
        val old = workout(from) ?: return startWorkout(null)
        val sets = sets(from)
        val id = tx {
            val wid = db.insert("workout", null, ContentValues().apply {
                put("name", old.name); old.routine?.let { put("routine", it) }
                put("started", System.currentTimeMillis()); put("ended", 0); put("note", "")
            })
            sets.forEach { s -> insertSet(s.copy(id = 0, workout = wid, done = false)) }
            wid
        }
        reloadWorkouts()
        return id
    }

    /** Ajoute un exercice à la fin d'une séance. */
    fun addExerciseToWorkout(workout: Long, exercise: Long) {
        val order = db.rawQuery("SELECT COALESCE(MAX(ord), -1) + 1 FROM workout_set WHERE workout=?", arrayOf(workout.toString()))
            .use { it.moveToFirst(); it.getInt(0) }
        val e = exercise(exercise)
        tx { insertSets(workout, exercise, order, if (e?.type == ExType.STRETCH) 1 else 3, 0) }
    }

    /**
     * [count] séries d'un exercice, préremplies d'après sa dernière séance terminée, sinon avec
     * la cible du programme ([target] : répétitions, ou secondes).
     */
    private fun insertSets(workout: Long, exercise: Long, order: Int, count: Int, target: Int) {
        val e = exercise(exercise)
        val last = lastSets(exercise, workout)
        val timed = e?.type?.timed == true
        for (i in 0 until count.coerceAtLeast(1)) {
            val ref = last.getOrNull(i) ?: last.lastOrNull()
            insertSet(
                WSet(
                    id = 0, workout = workout, exercise = exercise, order = order, index = i,
                    weight = ref?.weight ?: 0.0,
                    reps = if (timed) 0 else ref?.reps ?: target.takeIf { it > 0 } ?: 10,
                    seconds = if (!timed) 0 else ref?.seconds ?: target.takeIf { it > 0 } ?: e?.seconds?.takeIf { it > 0 } ?: 30,
                    warmup = false, done = false,
                )
            )
        }
    }

    private fun insertSet(s: WSet): Long = db.insert("workout_set", null, s.values())

    private fun WSet.values() = ContentValues().apply {
        put("workout", workout); put("exercise", exercise); put("ord", order); put("idx", index); put("weight", weight)
        put("reps", reps); put("seconds", seconds); put("warmup", if (warmup) 1 else 0); put("done", if (done) 1 else 0)
    }

    fun sets(workout: Long): List<WSet> =
        db.rawQuery("SELECT * FROM workout_set WHERE workout=? ORDER BY ord, idx, id", arrayOf(workout.toString())).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    WSet(
                        c.long("id"), c.long("workout"), c.long("exercise"), c.int("ord"), c.int("idx"),
                        c.getDouble(c.getColumnIndexOrThrow("weight")), c.int("reps"), c.int("seconds"),
                        c.int("warmup") == 1, c.int("done") == 1,
                    )
                )
            }
        }

    fun updateSet(s: WSet) {
        db.update("workout_set", s.values(), "id=?", arrayOf(s.id.toString()))
    }

    /** Ajoute une série à un exercice de la séance, copie de la dernière. */
    fun addSet(workout: Long, order: Int) {
        val list = sets(workout).filter { it.order == order }
        val last = list.lastOrNull() ?: return
        insertSet(last.copy(id = 0, index = list.maxOf { it.index } + 1, done = false, warmup = false))
    }

    fun deleteSet(id: Long) {
        db.delete("workout_set", "id=?", arrayOf(id.toString()))
    }

    fun removeExerciseFromWorkout(workout: Long, order: Int) {
        db.delete("workout_set", "workout=? AND ord=?", arrayOf(workout.toString(), order.toString()))
    }

    /** Échange un exercice de la séance avec son voisin ([dir] = −1 vers le haut, +1 vers le bas). */
    fun moveExerciseInWorkout(workout: Long, order: Int, dir: Int) {
        val orders = sets(workout).map { it.order }.distinct().sorted()
        val i = orders.indexOf(order)
        val j = i + dir
        if (i < 0 || j !in orders.indices) return
        val other = orders[j]
        tx {
            val w = workout.toString()
            db.execSQL("UPDATE workout_set SET ord=-1 WHERE workout=? AND ord=?", arrayOf(w, order.toString()))
            db.execSQL("UPDATE workout_set SET ord=? WHERE workout=? AND ord=?", arrayOf(order.toString(), w, other.toString()))
            db.execSQL("UPDATE workout_set SET ord=? WHERE workout=? AND ord=-1", arrayOf(other.toString(), w))
        }
    }

    /** Termine la séance : les séries non validées sont retirées. */
    fun finishWorkout(id: Long, note: String) {
        tx {
            db.delete("workout_set", "workout=? AND done=0", arrayOf(id.toString()))
            val v = ContentValues().apply { put("note", note) }
            if (workout(id)?.running == true) v.put("ended", System.currentTimeMillis())
            db.update("workout", v, "id=?", arrayOf(id.toString()))
        }
        reloadWorkouts()
    }

    fun renameWorkout(id: Long, name: String) {
        db.update("workout", ContentValues().apply { put("name", name) }, "id=?", arrayOf(id.toString()))
        reloadWorkouts()
    }

    fun deleteWorkout(id: Long) {
        tx {
            db.delete("workout_set", "workout=?", arrayOf(id.toString()))
            db.delete("workout", "id=?", arrayOf(id.toString()))
        }
        reloadWorkouts()
    }

    // ---------------------------------------------------------------- historique

    /** Séries validées (hors échauffement) de la dernière séance terminée contenant l'exercice. */
    fun lastSets(exercise: Long, excludeWorkout: Long = -1): List<DoneSet> {
        val wid = db.rawQuery(
            """SELECT w.id FROM workout w JOIN workout_set s ON s.workout=w.id
               WHERE s.exercise=? AND s.done=1 AND s.warmup=0 AND w.ended>0 AND w.id<>?
               ORDER BY w.started DESC LIMIT 1""",
            arrayOf(exercise.toString(), excludeWorkout.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else return emptyList() }
        return history(exercise).filter { it.workout == wid }
    }

    /** Toutes les séries validées (hors échauffement) d'un exercice, de la plus ancienne à la plus récente. */
    fun history(exercise: Long, excludeWorkout: Long = -1): List<DoneSet> =
        db.rawQuery(
            """SELECT s.workout, w.started, s.weight, s.reps, s.seconds FROM workout_set s JOIN workout w ON s.workout=w.id
               WHERE s.exercise=? AND s.done=1 AND s.warmup=0 AND w.id<>? ORDER BY w.started, s.idx""",
            arrayOf(exercise.toString(), excludeWorkout.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(DoneSet(c.getLong(0), c.getLong(1), c.getDouble(2), c.getInt(3), c.getInt(4))) } }

    /** (date de séance, muscle) de chaque exercice fait, pour les muscles récents. */
    fun musclesSince(since: Long): List<Pair<Long, String>> =
        db.rawQuery(
            """SELECT DISTINCT w.started, e.muscle FROM workout_set s JOIN workout w ON s.workout=w.id JOIN exercise e ON e.id=s.exercise
               WHERE s.done=1 AND w.started>=?""", arrayOf(since.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    /** Résumé d'une séance : séries validées et volume (kg). */
    fun summary(workout: Long): Pair<Int, Double> =
        db.rawQuery("SELECT COUNT(*), COALESCE(SUM(weight*reps), 0) FROM workout_set WHERE workout=? AND done=1 AND warmup=0", arrayOf(workout.toString()))
            .use { it.moveToFirst(); it.getInt(0) to it.getDouble(1) }

    // ---------------------------------------------------------------- sauvegarde

    fun export(): Backup.Data = Backup.Data(
        exercises = _exercises.value,
        routines = _routines.value,
        workouts = _workouts.value.orEmpty().filter { !it.running }.map { it to sets(it.id) },
    )

    /** Remplace toutes les données par celles de la sauvegarde. */
    fun replaceAll(d: Backup.Data) {
        tx {
            listOf("workout_set", "workout", "routine_item", "routine", "exercise").forEach { db.delete(it, null, null) }
            d.exercises.forEach { e ->
                db.insert("exercise", null, ContentValues().apply {
                    put("id", e.id); put("name", e.name); put("muscle", e.muscle); put("type", e.type.name); put("rest", e.rest)
                    put("seconds", e.seconds); put("per_side", if (e.perSide) 1 else 0); put("custom", if (e.custom) 1 else 0)
                    put("hidden", if (e.hidden) 1 else 0)
                })
            }
            d.routines.forEach { r ->
                db.insert("routine", null, ContentValues().apply { put("id", r.id); put("name", r.name); put("position", r.position) })
                r.items.forEachIndexed { i, it ->
                    db.insert("routine_item", null, ContentValues().apply {
                        put("routine", r.id); put("exercise", it.exercise); put("position", i); put("sets", it.sets); put("target", it.target)
                    })
                }
            }
            d.workouts.forEach { (w, sets) ->
                db.insert("workout", null, ContentValues().apply {
                    put("id", w.id); put("name", w.name); w.routine?.let { put("routine", it) }
                    put("started", w.started); put("ended", w.ended); put("note", w.note)
                })
                sets.forEach { insertSet(it.copy(id = 0, workout = w.id)) }
            }
        }
        reloadAll()
    }

    // ---------------------------------------------------------------- outils

    private inline fun <T> tx(block: () -> T): T {
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.str(c: String): String = getString(getColumnIndexOrThrow(c)).orEmpty()
    private fun Cursor.int(c: String) = getInt(getColumnIndexOrThrow(c))
    private fun Cursor.long(c: String) = getLong(getColumnIndexOrThrow(c))

    private class Db(private val ctx: Context) : SQLiteOpenHelper(ctx, "seances.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE exercise(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, muscle TEXT NOT NULL,
                   type TEXT NOT NULL, rest INTEGER NOT NULL DEFAULT 0, seconds INTEGER NOT NULL DEFAULT 0,
                   per_side INTEGER NOT NULL DEFAULT 0, custom INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE TABLE routine(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0)")
            db.execSQL(
                """CREATE TABLE routine_item(id INTEGER PRIMARY KEY AUTOINCREMENT, routine INTEGER NOT NULL, exercise INTEGER NOT NULL,
                   position INTEGER NOT NULL, sets INTEGER NOT NULL, target INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL(
                """CREATE TABLE workout(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, routine INTEGER,
                   started INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '')"""
            )
            db.execSQL(
                """CREATE TABLE workout_set(id INTEGER PRIMARY KEY AUTOINCREMENT, workout INTEGER NOT NULL, exercise INTEGER NOT NULL,
                   ord INTEGER NOT NULL, idx INTEGER NOT NULL, weight REAL NOT NULL DEFAULT 0, reps INTEGER NOT NULL DEFAULT 0,
                   seconds INTEGER NOT NULL DEFAULT 0, warmup INTEGER NOT NULL DEFAULT 0, done INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE INDEX set_workout ON workout_set(workout)")
            db.execSQL("CREATE INDEX set_exercise ON workout_set(exercise)")
            // Bibliothèque préremplie
            val json = ctx.assets.open("exercices.json").use { it.readBytes().decodeToString() }
            Library.parse(json).forEach { e ->
                db.insert("exercise", null, ContentValues().apply {
                    put("name", e.name); put("muscle", e.muscle); put("type", e.type.name); put("rest", e.rest)
                    put("seconds", e.seconds); put("per_side", if (e.perSide) 1 else 0)
                })
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}
