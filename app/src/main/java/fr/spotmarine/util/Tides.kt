package fr.spotmarine.util

import fr.spotmarine.data.Marine
import fr.spotmarine.data.Spot
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port rattaché à Brest : décalages horaires moyens (min) des PM / BM et conversion des hauteurs
 * h = a + b · h(Brest), calés sur les annuaires SHOM.
 */
class TidePort(
    val id: String, val name: String, val lat: Double, val lon: Double,
    val hwMin: Double, val lwMin: Double, val a: Double, val b: Double, val estuary: Boolean = false,
)

/** Courbe de marée d'un spot : série régulière, PM/BM et origine des données. */
class TideSeries(
    val time: LongArray, val h: DoubleArray, val events: List<TideEvent>,
    /** Port de référence, ou null si la courbe vient du modèle Open-Meteo (moins précis). */
    val port: TidePort?,
) {
    val official get() = port != null

    /** Coefficient du jour : astronomique si calé sur Brest, sinon estimation à partir du modèle. */
    fun coefficient(dayStart: Long, dayEnd: Long): Int? =
        if (port != null) events.firstOrNull { it.high && it.time in dayStart until dayEnd }?.let { TideHarmonics.coefficient(it.time) }
        else Tide.coefficient(events, dayStart, dayEnd)
}

object Tides {
    private const val MAX_KM = 35.0
    private const val STEP = 900L // 15 min

    /** Ports imposés quand le plus proche n'est pas représentatif (côte exposée vs baie / ria). */
    private val OVERRIDES = mapOf("goulien" to "83", "ste_barbe" to "100", "guidel" to "98")

    /** Valeur de [Spot.tidePort] qui force le modèle Open-Meteo. */
    const val MODEL = "model"

    fun ports(): List<TidePort> = TideData.PORTS.toList()

    fun portFor(spot: Spot): TidePort? {
        when (spot.tidePort) {
            null -> Unit
            MODEL -> return null
            else -> TideData.PORTS.firstOrNull { it.id == spot.tidePort }?.let { return it }
        }
        OVERRIDES[spot.id]?.let { id -> TideData.PORTS.firstOrNull { it.id == id }?.let { return it } }
        return TideData.PORTS.filter { !it.estuary }
            .map { it to km(spot.lat, spot.lon, it.lat, it.lon) }
            .filter { it.second <= MAX_KM }
            .minByOrNull { it.second }?.first
    }

    /**
     * Marée du spot entre [from] et [to] : prédiction harmonique (Brest + port rattaché) si un port
     * est à moins de 35 km, sinon hauteur d'eau du modèle Open-Meteo.
     */
    fun forSpot(spot: Spot, marine: Marine?, from: Long, to: Long): TideSeries? {
        val port = portFor(spot)
        if (port == null) {
            val m = marine ?: return null
            return TideSeries(m.time, m.seaLevel, Tide.extrema(m.time, m.seaLevel), null)
        }
        val margin = 16 * 3600L
        val events = TideHarmonics.brestExtrema(from - margin, to + margin).map { e ->
            TideEvent(
                e.time + ((if (e.high) port.hwMin else port.lwMin) * 60).toLong(),
                port.a + port.b * e.height,
                e.high,
            )
        }
        val start = from - from % STEP
        val n = ((to - start) / STEP).toInt() + 1
        val time = LongArray(n) { start + it * STEP }
        val h = DoubleArray(n) { heightBetween(events, time[it]) }
        return TideSeries(time, h, events.filter { it.time in (from - 7 * 3600)..(to + 7 * 3600) }, port)
    }

    /** Interpolation en cosinus entre deux extrema consécutifs (méthode des ports rattachés). */
    private fun heightBetween(ev: List<TideEvent>, t: Long): Double {
        val i = ev.indexOfFirst { it.time > t }
        if (i <= 0) return Double.NaN
        val a = ev[i - 1]; val b = ev[i]
        val f = (t - a.time).toDouble() / (b.time - a.time)
        return a.height + (b.height - a.height) * (1 - cos(PI * f)) / 2
    }

    private fun km(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val r = PI / 180
        val dLa = (la2 - la1) * r; val dLo = (lo2 - lo1) * r
        val x = sin(dLa / 2).let { it * it } + cos(la1 * r) * cos(la2 * r) * sin(dLo / 2).let { it * it }
        return 2 * 6371 * asin(sqrt(x))
    }
}
