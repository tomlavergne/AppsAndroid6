package fr.spotmarine.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Fmt {
    private val FR = Locale.FRANCE
    private val hm = SimpleDateFormat("HH:mm", FR)
    private val hOnly = SimpleDateFormat("HH'h'", FR)
    private val dayShort = SimpleDateFormat("EEE d", FR)
    private val dayLong = SimpleDateFormat("EEEE d MMMM", FR)

    fun hm(sec: Long): String = hm.format(Date(sec * 1000))
    fun h(sec: Long): String = hOnly.format(Date(sec * 1000))
    fun dayShort(sec: Long): String = dayShort.format(Date(sec * 1000)).replaceFirstChar { it.uppercase() }
    fun dayLong(sec: Long): String = dayLong.format(Date(sec * 1000)).replaceFirstChar { it.uppercase() }

    fun int(v: Double): String = if (v.isNaN()) "—" else v.roundToInt().toString()
    fun one(v: Double): String = if (v.isNaN()) "—" else String.format(FR, "%.1f", v)

    fun ago(ms: Long): String {
        val min = ((System.currentTimeMillis() - ms) / 60_000).coerceAtLeast(0)
        return when {
            min < 1 -> "à l'instant"
            min < 60 -> "il y a $min min"
            min < 48 * 60 -> "il y a ${min / 60} h"
            else -> "il y a ${min / 1440} j"
        }
    }

    fun bytes(b: Long): String = if (b < 1024 * 1024) "${(b / 1024.0).roundToInt()} Ko" else one(b / 1048576.0) + " Mo"

    /** Début du jour local (epoch s) décalé de [plusDays]. */
    fun dayStart(nowSec: Long, plusDays: Int = 0): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = nowSec * 1000
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, plusDays)
        return c.timeInMillis / 1000
    }

    fun hourOfDay(sec: Long): Int = Calendar.getInstance().apply { timeInMillis = sec * 1000 }.get(Calendar.HOUR_OF_DAY)

    fun isWeekend(sec: Long): Boolean {
        val d = Calendar.getInstance().apply { timeInMillis = sec * 1000 }.get(Calendar.DAY_OF_WEEK)
        return d == Calendar.SATURDAY || d == Calendar.SUNDAY
    }

    fun nowSec() = System.currentTimeMillis() / 1000
}
