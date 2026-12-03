package fr.seances

import fr.seances.data.Backup
import fr.seances.data.ExType
import fr.seances.data.Exercise
import fr.seances.data.Library
import fr.seances.data.Routine
import fr.seances.data.RoutineItem
import fr.seances.data.WSet
import fr.seances.data.Workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DataTest {
    @Test fun bibliothequePreremplie() {
        val f = listOf("src/main/assets/exercices.json", "apps/seances/src/main/assets/exercices.json").map(::File).first { it.exists() }
        val list = Library.parse(f.readText())
        assertTrue(list.size > 80)
        assertTrue(list.all { it.muscle in Library.MUSCLES })
        assertEquals(list.size, list.map { it.name }.distinct().size)
        val stretches = list.filter { it.type == ExType.STRETCH }
        assertTrue(stretches.size >= 15 && stretches.all { it.seconds > 0 })
        assertTrue(stretches.any { it.perSide })
    }

    @Test fun sauvegardeAllerRetour() {
        val d = Backup.Data(
            exercises = listOf(Exercise(1, "Squat", "Quadriceps", ExType.WEIGHT, rest = 150), Exercise(2, "Planche", "Abdominaux", ExType.DURATION, seconds = 45, custom = true)),
            routines = listOf(Routine(5, "Jambes", 0, listOf(RoutineItem(1, 4, 8), RoutineItem(2, 2, 60)))),
            workouts = listOf(Workout(9, "Jambes", 5, 1000, 5000, "bien") to listOf(WSet(0, 9, 1, 0, 0, 82.5, 8, 0, false, true))),
        )
        val back = Backup.fromJson(Backup.toJson(d, 1))
        assertEquals(d.exercises, back.exercises)
        assertEquals(d.routines, back.routines)
        assertEquals(d.workouts.single().first, back.workouts.single().first)
        assertEquals(82.5, back.workouts.single().second.single().weight, 1e-9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refuseUnAutreFichier() { Backup.fromJson("{\"format\":\"lecture-backup\"}") }
}
