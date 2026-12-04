package fr.carte.map

import android.os.Bundle
import android.view.View
import fr.carte.data.Place

/**
 * Ce dont l'écran de la carte a besoin, quel que soit le moteur : vectoriel ([VectorEngine], MapLibre)
 * ou classique ([ClassicEngine], osmdroid, léger). Points en (longitude, latitude).
 */
interface MapEngine {
    val view: View

    interface Listener {
        fun onLongPress(lat: Double, lon: Double)
        /** Appui simple en ([lat], [lon]) ; [placeId] si un lieu enregistré a été touché. Vrai si l'appui est traité. */
        fun onTap(lat: Double, lon: Double, placeId: Long?): Boolean
        /** L'utilisateur a déplacé la carte du doigt (on arrête de suivre sa position). */
        fun onUserGesture()
    }

    var listener: Listener?

    /** Exécute [f] quand la carte est prête (style chargé, taille connue). */
    fun ready(f: () -> Unit)

    fun center(): Pair<Double, Double>?
    fun zoom(): Double
    fun moveTo(lat: Double, lon: Double, zoom: Double?, animate: Boolean = true)
    /** Cadre les points, en laissant [top] et [bottom] pixels libres (barres et fiches). */
    fun fit(points: List<DoubleArray>, top: Int, bottom: Int)
    /** Zone visible : nord, sud, est, ouest. */
    fun bounds(): DoubleArray?

    fun setRoute(points: List<DoubleArray>)
    fun setTrack(points: List<DoubleArray>)
    fun setRecording(points: List<DoubleArray>)
    fun setPlaces(places: List<Place>)
    fun setPin(lat: Double?, lon: Double?)
    /** Points de l'itinéraire, avec leur pastille (A, 1, 2…, B). */
    fun setStops(stops: List<StopMark>)
    fun setMe(lat: Double, lon: Double, accuracy: Float?)

    fun onCreate(saved: Bundle?)
    fun onStart()
    fun onResume()
    fun onPause()
    fun onStop()
    fun onDestroy()
    fun onSaveInstanceState(out: Bundle)
    fun onLowMemory()
}

/**
 * Marges haut et bas d'un cadrage : barres [top] et [bottom] plus un peu d'air [pad]. Sur un petit
 * écran, l'air est réduit d'abord, puis les marges, pour qu'il reste toujours au moins un quart de
 * [height] à montrer (une grande fiche ne doit pas rendre le cadrage impossible).
 */
fun fitMargins(height: Int, top: Int, bottom: Int, pad: Int): Pair<Int, Int> {
    val minFree = height / 4
    val spare = height - top - bottom - minFree
    if (spare >= 0) { val p = minOf(pad, spare / 2); return top + p to bottom + p }
    val k = (height - minFree).coerceAtLeast(0).toDouble() / (top + bottom)
    return (top * k).toInt() to (bottom * k).toInt()
}

class StopMark(val lat: Double, val lon: Double, val label: String)

/** Couleurs communes aux deux moteurs. */
class MapColors(val accent: Int, val dark: Boolean, val track: Int) {
    val me = android.graphics.Color.rgb(0x2F, 0x80, 0xED)
    val halo = if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    val text = if (dark) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    /** Texte sur l'accent : noir sur les accents clairs (mode sombre), blanc sinon. */
    val onAccent = if (androidx.core.graphics.ColorUtils.calculateLuminance(accent) > 0.5) android.graphics.Color.BLACK else android.graphics.Color.WHITE
}
