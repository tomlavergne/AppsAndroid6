package fr.spotmarine.util

import fr.spotmarine.R

object Sky {
    fun icon(code: Int, day: Boolean): Int = when (code) {
        0, 1 -> if (day) R.drawable.ic_sky_clear else R.drawable.ic_sky_night
        2 -> if (day) R.drawable.ic_sky_partly else R.drawable.ic_sky_partly_night
        3 -> R.drawable.ic_sky_cloud
        45, 48 -> R.drawable.ic_sky_fog
        in 51..67, in 80..82 -> R.drawable.ic_sky_rain
        in 71..77, 85, 86 -> R.drawable.ic_sky_snow
        in 95..99 -> R.drawable.ic_sky_storm
        else -> R.drawable.ic_sky_cloud
    }

    fun label(code: Int): String = when (code) {
        0 -> "Ciel clair"
        1 -> "Peu nuageux"
        2 -> "Éclaircies"
        3 -> "Couvert"
        45, 48 -> "Brouillard"
        in 51..57 -> "Bruine"
        in 61..67 -> "Pluie"
        in 71..77 -> "Neige"
        in 80..82 -> "Averses"
        85, 86 -> "Averses de neige"
        in 95..99 -> "Orages"
        else -> "—"
    }
}
