package fr.seances.stats

import fr.seances.data.DoneSet
import fr.seances.data.ExType
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** Calculs sans Android (testés sur JVM) : 1RM, records, courbes, régularité. Pas de java.time (absent d'Android 6). */
object Stats {
    /** 1RM estimé, formule d'Epley. */
    fun oneRm(weight: Double, reps: Int): Double = when {
        reps <= 0 || weight <= 0 -> 0.0
        reps == 1 -> weight
        else -> weight * (1 + reps / 30.0)
    }

    enum class Metric(val label: String) {
        MAX_WEIGHT("Charge max"), ONE_RM("1RM estimé"), VOLUME("Volume"), MAX_REPS("Répétitions max"), MAX_SECONDS("Durée max");
    }

    fun metricsFor(type: ExType): List<Metric> = when (type) {
        ExType.WEIGHT -> listOf(Metric.ONE_RM, Metric.MAX_WEIGHT, Metric.VOLUME)
        ExType.BODYWEIGHT -> listOf(Metric.MAX_REPS, Metric.VOLUME)
        ExType.DURATION, ExType.STRETCH -> listOf(Metric.MAX_SECONDS)
    }

    /** Valeur d'une métrique pour les séries d'une séance. Volume au poids du corps = total des répétitions. */
    fun value(metric: Metric, sets: List<DoneSet>, type: ExType): Double = when (metric) {
        Metric.MAX_WEIGHT -> sets.maxOfOrNull { it.weight } ?: 0.0
        Metric.ONE_RM -> sets.maxOfOrNull { oneRm(it.weight, it.reps) } ?: 0.0
        Metric.VOLUME -> if (type == ExType.WEIGHT) sets.sumOf { it.weight * it.reps } else sets.sumOf { it.reps }.toDouble()
        Metric.MAX_REPS -> (sets.maxOfOrNull { it.reps } ?: 0).toDouble()
        Metric.MAX_SECONDS -> (sets.maxOfOrNull { it.seconds } ?: 0).toDouble()
    }

    /** Un point par séance, dans l'ordre chronologique. */
    fun series(history: List<DoneSet>, metric: Metric, type: ExType): List<Pair<Long, Double>> =
        history.groupBy { it.workout }.values
            .map { sets -> sets.first().date to value(metric, sets, type) }
            .sortedBy { it.first }

    /**
     * Records battus par la série [s] par rapport aux séries validées des séances précédentes
     * ([previous]). Aucun record à la toute première séance d'un exercice : tout serait record.
     */
    fun newRecords(type: ExType, s: DoneSet, previous: List<DoneSet>): List<String> {
        if (previous.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        when (type) {
            ExType.WEIGHT -> {
                if (s.reps > 0 && s.weight > previous.maxOf { it.weight } + 1e-9) out += "Charge max : ${Fmt.kg(s.weight)}"
                else {
                    val best = previous.maxOf { oneRm(it.weight, it.reps) }
                    val now = oneRm(s.weight, s.reps)
                    if (now > best + 1e-9) out += "1RM estimé : ${Fmt.kg(now)}"
                }
            }
            ExType.BODYWEIGHT -> {
                // Répétitions max, avec au moins le même lest (ou moins d'assistance)
                val comparable = previous.filter { it.weight >= s.weight - 1e-9 }
                if (s.reps > (comparable.maxOfOrNull { it.reps } ?: 0)) out += "Répétitions max : ${s.reps}" + if (abs(s.weight) > 1e-9) " (${Fmt.signedKg(s.weight)})" else ""
            }
            ExType.DURATION, ExType.STRETCH ->
                if (s.seconds > previous.maxOf { it.seconds }) out += "Durée max : ${Fmt.duration(s.seconds)}"
        }
        return out
    }

    /** Meilleures performances, pour la fiche d'un exercice. */
    fun bests(type: ExType, history: List<DoneSet>): List<Pair<String, String>> {
        if (history.isEmpty()) return emptyList()
        return when (type) {
            ExType.WEIGHT -> {
                val heaviest = history.maxWith(compareBy<DoneSet> { it.weight }.thenBy { it.reps })
                val rm = history.maxBy { oneRm(it.weight, it.reps) }
                val vol = series(history, Metric.VOLUME, type).maxOf { it.second }
                listOf(
                    "Charge max" to "${Fmt.kg(heaviest.weight)} × ${heaviest.reps}",
                    "1RM estimé" to Fmt.kg(oneRm(rm.weight, rm.reps)),
                    "Volume d'une séance" to Fmt.kg(vol),
                )
            }
            ExType.BODYWEIGHT -> {
                val best = history.maxWith(compareBy<DoneSet> { it.reps }.thenBy { it.weight })
                listOf(
                    "Répétitions max" to "${best.reps}" + if (abs(best.weight) > 1e-9) " (${Fmt.signedKg(best.weight)})" else "",
                    "Total d'une séance" to "${series(history, Metric.VOLUME, type).maxOf { it.second }.roundToInt()} rép.",
                )
            }
            ExType.DURATION, ExType.STRETCH -> listOf("Durée max" to Fmt.duration(history.maxOf { it.seconds }))
        }
    }

    // ---------------------------------------------------------------- régularité

    /** Jour (depuis 1970, heure locale) du lundi de la semaine de [t]. */
    fun weekStart(t: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz, Locale.FRANCE)
        c.timeInMillis = t
        c.set(Calendar.HOUR_OF_DAY, 12); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val fromMonday = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        c.add(Calendar.DAY_OF_YEAR, -fromMonday)
        val local = c.timeInMillis + tz.getOffset(c.timeInMillis)
        // Division entière arrondie vers le bas, écrite à la main (Math.floorDiv : Android 7+)
        return if (local >= 0) local / 86_400_000L else (local - 86_399_999L) / 86_400_000L
    }

    /** Jour (depuis 1970, heure locale) de [t]. */
    fun dayIndex(t: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val local = t + tz.getOffset(t)
        return if (local >= 0) local / 86_400_000L else (local - 86_399_999L) / 86_400_000L
    }

    /** Séances de la semaine en cours. */
    fun thisWeek(dates: List<Long>, now: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val w = weekStart(now, tz)
        return dates.count { weekStart(it, tz) == w }
    }

    /**
     * Semaines consécutives avec au moins une séance, jusqu'à cette semaine. Une semaine en cours
     * encore vide ne casse pas la série.
     */
    fun streak(dates: List<Long>, now: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val weeks = dates.map { weekStart(it, tz) }.toHashSet()
        var w = weekStart(now, tz)
        if (w !in weeks) w -= 7
        var n = 0
        while (w in weeks) { n++; w -= 7 }
        return n
    }

    /** Muscles travaillés depuis [days] jours, du plus récent au plus ancien. */
    fun recentMuscles(entries: List<Pair<Long, String>>, now: Long, days: Int = 7): List<Pair<String, Long>> =
        entries.filter { now - it.first <= days * 86_400_000L && it.first <= now + 60_000 }
            .groupBy { it.second }
            .map { (m, l) -> m to l.maxOf { it.first } }
            .sortedByDescending { it.second }
}

/** Mise en forme française des valeurs. */
object Fmt {
    /** 42,5 kg ; 40 kg. */
    fun kg(v: Double): String = num(v) + " kg"

    /** +10 kg (lest) ou −15 kg (assistance). */
    fun signedKg(v: Double): String = (if (v > 0) "+" else "−") + num(abs(v)) + " kg"

    fun num(v: Double): String {
        val r = (v * 100).roundToInt() / 100.0
        return if (r == r.toLong().toDouble()) r.toLong().toString()
        else String.format(Locale.FRANCE, "%.2f", r).trimEnd('0').trimEnd(',')
    }

    /** 45 s ; 1:30 ; 1 h 05. */
    fun duration(sec: Int): String = when {
        sec < 60 -> "$sec s"
        sec < 3600 -> String.format(Locale.FRANCE, "%d:%02d", sec / 60, sec % 60)
        else -> String.format(Locale.FRANCE, "%d h %02d", sec / 3600, (sec % 3600) / 60)
    }

    /** Chronomètre : 12:05 ou 1:02:05. */
    fun clock(sec: Long): String = if (sec >= 3600) String.format(Locale.FRANCE, "%d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60)
    else String.format(Locale.FRANCE, "%d:%02d", sec / 60, sec % 60)

    fun count(n: Int, one: String, many: String) = "$n ${if (n > 1) many else one}"
}
