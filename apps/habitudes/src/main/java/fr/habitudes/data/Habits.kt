package fr.habitudes.data

import java.util.TimeZone
import kotlin.math.roundToInt

/** Oui/non, quantité à atteindre, ou mauvaise habitude à éviter (on note les écarts). */
enum class Kind { CHECK, AMOUNT, AVOID }

/** Chaque jour, certains jours de la semaine, ou un nombre de fois par semaine / par mois. */
enum class Freq { DAILY, DAYS, WEEKLY, MONTHLY }

enum class Moment(val label: String) {
    MORNING("Matin"), AFTERNOON("Après-midi"), EVENING("Soir"), ANY("À tout moment"),
}

data class Habit(
    val id: Long = 0,
    val name: String,
    val kind: Kind = Kind.CHECK,
    /** Quantité visée par jour (quantité) ; 1 sinon. */
    val goal: Int = 1,
    val unit: String = "",
    val freq: Freq = Freq.DAILY,
    /** Jours prévus (Freq.DAYS) : bit 0 = lundi … bit 6 = dimanche. */
    val days: Int = ALL_DAYS,
    /** Nombre de fois visé par semaine ou par mois. */
    val times: Int = 3,
    val moment: Moment = Moment.ANY,
    /** Heure du rappel en minutes depuis minuit ; -1 = aucun. */
    val remindMin: Int = -1,
    val position: Int = 0,
    val archived: Boolean = false,
    /** Premier jour suivi : rien avant ne compte comme un échec. */
    val created: Int,
) {
    /** Une habitude à éviter se suit chaque jour. */
    val effectiveFreq get() = if (kind == Kind.AVOID) Freq.DAILY else freq

    companion object {
        const val ALL_DAYS = 0b1111111
    }
}

/** Valeurs notées par jour : 1 = fait (oui/non), la quantité, ou 1 = écart (à éviter). Absent = 0. */
typealias History = Map<Int, Int>

/** État d'une période (un jour, une semaine ou un mois selon la fréquence). */
enum class Status { SUCCESS, FAIL, SKIP, OPEN }

object Habits {

    fun done(h: Habit, value: Int): Boolean = when (h.kind) {
        Kind.CHECK -> value >= 1
        Kind.AMOUNT -> value >= h.goal.coerceAtLeast(1)
        Kind.AVOID -> value == 0
    }

    fun doneOn(h: Habit, hist: History, day: Int) = done(h, hist[day] ?: 0)

    /** Le jour fait partie de ceux prévus (seule la fréquence « certains jours » en exclut). */
    fun scheduled(h: Habit, day: Int): Boolean =
        h.effectiveFreq != Freq.DAYS || (h.days shr Days.weekday(day)) and 1 == 1

    // --- Périodes ---

    fun periodStart(h: Habit, day: Int): Int = when (h.effectiveFreq) {
        Freq.WEEKLY -> Days.weekStart(day)
        Freq.MONTHLY -> Days.monthStart(day)
        else -> day
    }

    fun periodEnd(h: Habit, start: Int): Int = when (h.effectiveFreq) {
        Freq.WEEKLY -> start + 6
        Freq.MONTHLY -> Days.monthEnd(start)
        else -> start
    }

    private fun previous(h: Habit, start: Int): Int = periodStart(h, start - 1)
    private fun next(h: Habit, start: Int): Int = periodEnd(h, start) + 1

    /** Fois visées dans la période. */
    fun target(h: Habit, start: Int): Int = when (h.effectiveFreq) {
        Freq.WEEKLY, Freq.MONTHLY -> h.times.coerceIn(1, periodEnd(h, start) - start + 1)
        else -> 1
    }

    /** Jours réussis entre [from] et [to] inclus. */
    fun count(h: Habit, hist: History, from: Int, to: Int): Int = (from..to).count { doneOn(h, hist, it) }

    /**
     * Réussite de la période commençant à [start], vue le jour [today] :
     * OPEN = période en cours pas encore réussie (ne casse pas la série) ; SKIP = jour non prévu, ou
     * première période entamée avant le début du suivi sans être réussie.
     */
    fun status(h: Habit, hist: History, start: Int, today: Int): Status {
        val end = periodEnd(h, start)
        return when (h.effectiveFreq) {
            Freq.DAILY, Freq.DAYS -> when {
                !scheduled(h, start) -> Status.SKIP
                doneOn(h, hist, start) -> Status.SUCCESS
                h.kind != Kind.AVOID && start >= today -> Status.OPEN
                else -> Status.FAIL
            }
            Freq.WEEKLY, Freq.MONTHLY -> when {
                count(h, hist, start, minOf(end, today)) >= target(h, start) -> Status.SUCCESS
                end >= today -> Status.OPEN
                start < h.created -> Status.SKIP
                else -> Status.FAIL
            }
        }
    }

    /** Série en cours : périodes réussies d'affilée, la période en cours comptant dès qu'elle est réussie. */
    fun streak(h: Habit, hist: History, today: Int): Int {
        val first = periodStart(h, h.created)
        var p = periodStart(h, today)
        var n = 0
        while (p >= first) {
            when (status(h, hist, p, today)) {
                Status.SUCCESS -> n++
                Status.FAIL -> return n
                Status.SKIP, Status.OPEN -> {}
            }
            p = previous(h, p)
        }
        return n
    }

    /** Meilleure série depuis le début du suivi. */
    fun best(h: Habit, hist: History, today: Int): Int {
        var p = periodStart(h, h.created)
        val last = periodStart(h, today)
        var run = 0
        var best = 0
        while (p <= last) {
            when (status(h, hist, p, today)) {
                Status.SUCCESS -> { run++; best = maxOf(best, run) }
                Status.FAIL -> run = 0
                Status.SKIP, Status.OPEN -> {}
            }
            p = next(h, p)
        }
        return best
    }

    /** Taux de réussite (0-100) sur les [days] derniers jours ; null si rien à juger encore. */
    fun rate(h: Habit, hist: History, today: Int, days: Int): Int? {
        val from = maxOf(h.created, today - days + 1)
        var p = periodStart(h, from)
        var ok = 0
        var total = 0
        while (p <= today) {
            when (status(h, hist, p, today)) {
                Status.SUCCESS -> { ok++; total++ }
                Status.FAIL -> total++
                Status.SKIP, Status.OPEN -> {}
            }
            p = next(h, p)
        }
        return if (total == 0) null else (ok * 100f / total).roundToInt()
    }

    /** À faire aujourd'hui (rappels, bilan du soir) : prévu, pas encore fait, objectif de la période pas atteint. */
    fun dueToday(h: Habit, hist: History, today: Int): Boolean {
        if (h.kind == Kind.AVOID || h.archived || doneOn(h, hist, today)) return false
        return when (h.effectiveFreq) {
            Freq.DAILY -> true
            Freq.DAYS -> scheduled(h, today)
            Freq.WEEKLY, Freq.MONTHLY -> {
                val start = periodStart(h, today)
                count(h, hist, start, today) < target(h, start)
            }
        }
    }

    // --- Libellés ---

    fun streakLabel(h: Habit, n: Int): String = when {
        h.kind == Kind.AVOID -> if (n <= 1) "$n jour sans" else "$n jours sans"
        h.effectiveFreq == Freq.WEEKLY -> if (n <= 1) "$n semaine" else "$n semaines"
        h.effectiveFreq == Freq.MONTHLY -> "$n mois"
        else -> if (n <= 1) "$n jour" else "$n jours"
    }

    /** « 2/3 cette semaine », « 5/8 verres » ; null si rien à dire. */
    fun progress(h: Habit, hist: History, today: Int): String? {
        val parts = mutableListOf<String>()
        if (h.kind == Kind.AMOUNT) parts += "${hist[today] ?: 0}/${h.goal}${if (h.unit.isBlank()) "" else " " + h.unit}"
        when (h.effectiveFreq) {
            Freq.WEEKLY, Freq.MONTHLY -> {
                val start = periodStart(h, today)
                val c = count(h, hist, start, today)
                parts += "$c/${target(h, start)} ${if (h.effectiveFreq == Freq.WEEKLY) "cette semaine" else "ce mois-ci"}"
            }
            else -> {}
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun frequencyLabel(h: Habit): String = when (h.effectiveFreq) {
        Freq.DAILY -> "Chaque jour"
        Freq.DAYS -> daysLabel(h.days)
        Freq.WEEKLY -> "${h.times} fois par semaine"
        Freq.MONTHLY -> "${h.times} fois par mois"
    }

    fun daysLabel(mask: Int): String = when (mask and Habit.ALL_DAYS) {
        Habit.ALL_DAYS -> "Chaque jour"
        0b0011111 -> "En semaine"
        0b1100000 -> "Le week-end"
        else -> (0..6).filter { (mask shr it) and 1 == 1 }.joinToString(", ") { Days.weekdayName(it).take(3) + "." }
    }

    // --- Rappels ---

    /** Prochain rappel de l'habitude après [now] (jours prévus seulement) ; 0 si aucun. */
    fun nextReminder(h: Habit, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        if (h.remindMin < 0 || h.archived) return 0
        val today = Days.today(now, tz)
        for (d in today..today + 8) {
            if (!scheduled(h, d)) continue
            val t = Days.at(d, h.remindMin, tz)
            if (t > now) return t
        }
        return 0
    }

    /** Prochaine heure [minute] (bilan du soir) après [now] ; 0 si désactivé. */
    fun nextDaily(minute: Int, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        if (minute < 0) return 0
        val today = Days.today(now, tz)
        return (today..today + 2).map { Days.at(it, minute, tz) }.first { it > now }
    }
}
