package fr.spotmarine

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import fr.spotmarine.data.Prefs
import fr.spotmarine.data.Spot
import fr.spotmarine.data.WeatherRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val repo = WeatherRepository(app)

    private val _spot = MutableStateFlow(prefs.activeSpot)
    val spot: StateFlow<Spot> = _spot

    /** Incrémenté quand la liste des favoris change. */
    val favoritesVersion = MutableStateFlow(0)

    /** Incrémenté quand les règles d'alerte changent. */
    val rulesVersion = MutableStateFlow(0)

    /** Incrémenté quand un réglage d'affichage change (unités, prévisions…). */
    val settingsVersion = MutableStateFlow(0)

    fun settingsChanged() { settingsVersion.value++ }

    /** Remplace un spot modifié (nom, orientation, port de marée) en gardant sa place. */
    fun updateSpot(s: Spot) {
        prefs.favorites = prefs.favorites.map { if (it.id == s.id) s else it }
        favoritesVersion.value++
        if (_spot.value.id == s.id) select(s)
    }

    /** Déplace un favori dans la liste (ordre du menu des favoris). */
    fun moveSpot(from: Int, to: Int) {
        val l = prefs.favorites.toMutableList()
        if (from !in l.indices || to !in l.indices) return
        l.add(to, l.removeAt(from))
        prefs.favorites = l
        favoritesVersion.value++
    }

    fun select(s: Spot) {
        prefs.activeSpotId = s.id
        _spot.value = s
    }

    fun addFavorite(s: Spot) {
        prefs.favorites = prefs.favorites.filterNot { it.id == s.id } + s
        favoritesVersion.value++
        select(s)
    }

    fun removeFavorite(s: Spot) {
        val left = prefs.favorites.filterNot { it.id == s.id }
        prefs.favorites = left
        prefs.rules = prefs.rules.filterNot { it.spotId == s.id }
        favoritesVersion.value++
        rulesVersion.value++
        if (_spot.value.id == s.id) select(prefs.favorites.first())
    }
}
