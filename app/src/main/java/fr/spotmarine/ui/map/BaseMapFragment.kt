package fr.spotmarine.ui.map

import fr.spotmarine.util.Units
import android.os.Bundle
import android.view.View
import androidx.annotation.LayoutRes
import androidx.appcompat.widget.TooltipCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.R
import fr.spotmarine.data.Grid
import fr.spotmarine.data.GridSpec
import fr.spotmarine.data.Loaded
import fr.spotmarine.data.Spot
import fr.spotmarine.data.WeatherRepository
import fr.spotmarine.databinding.MapControlsBinding
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Nav
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Logique commune aux deux cartes (raster osmdroid, vectorielle MapLibre) : grille adaptée à la zone
 * visible, calques, curseur temporel, légende, bandeau de vent fort, spots favoris.
 * Les sous-classes fournissent la zone visible et l'affichage du champ et des spots.
 */
abstract class BaseMapFragment(@LayoutRes layout: Int) : Fragment(layout) {
    protected val vm: MainViewModel by activityViewModels()
    protected var controls: MapControlsBinding? = null
    private var grid: Loaded<Grid>? = null
    private var loadJob: Job? = null
    private var loadingKey: String? = null
    /** Échéance choisie par l'utilisateur (epoch s), conservée quand la grille change. */
    private var selectedTime = 0L
    private var galeDismissed = false
    /** Dernière erreur signalée, pour ne pas répéter le même message à chaque déplacement. */
    private var lastError: String? = null

    private val layerButtons get() = controls?.let { listOf(it.l0, it.l1, it.l2, it.l3) } ?: emptyList()

    /** Zone visible (nord, sud, est, ouest) ou null si la carte n'est pas prête. */
    protected abstract fun visibleBounds(): DoubleArray?

    /** Affiche le champ coloré (null = rien) pour une échéance et un calque. */
    protected abstract fun showField(grid: Grid?, step: Int, layer: Layer)

    protected abstract fun showSpots(spots: List<Spot>, activeId: String)

    /** À appeler par la sous-classe dans onViewCreated, après avoir créé la carte. */
    protected fun setupControls(view: View) {
        val c = MapControlsBinding.bind(view.findViewById(R.id.controls))
        controls = c
        layerButtons.forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        c.layers.check(layerButtons[vm.prefs.mapLayer.coerceIn(0, 3)].id)
        c.layers.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            vm.prefs.mapLayer = layerButtons.indexOfFirst { it.id == id }
            render()
            refresh(false) // charge la mer si le calque en a besoin
        }
        c.slider.addOnChangeListener { _, v, fromUser ->
            if (fromUser) selectedTime = grid?.data?.time?.getOrNull((v / 3).toInt()) ?: selectedTime
            render()
        }
        c.galeBanner.setOnClickListener { galeDismissed = true; it.visibility = View.GONE }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.spot.combine(vm.favoritesVersion) { s, _ -> s }.collect { s -> showSpots(vm.prefs.favorites, s.id) }
            }
        }
        // Unité de vent changée dans les Réglages : valeurs, échelle et bandeau à re-afficher
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.settingsVersion.collect { render() } }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            grid = vm.prefs.lastGridKey?.let { vm.repo.peekGrid(it) }
            setupSlider(); render()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        loadJob?.cancel()
        loadingKey = null
        controls = null
    }

    /** Fin d'un déplacement / zoom : mémorise la vue (zoom au format osmdroid) et recharge si besoin. */
    protected fun onCameraIdle(lat: Double, lon: Double, osmZoom: Double) {
        vm.prefs.mapLat = lat
        vm.prefs.mapLon = lon
        vm.prefs.mapZoom = osmZoom
        if (!isHidden) refresh(false)
    }

    protected fun openSpot(s: Spot) {
        vm.select(s)
        (activity as? MainActivity)?.openTab(R.id.nav_spot)
    }

    /** Re-affiche le champ courant (ex. une fois le style de la carte chargé). */
    protected fun redraw() = render()

    /** Charge la grille adaptée à la zone visible, sauf si la grille affichée la couvre déjà au bon pas. */
    protected fun refresh(force: Boolean) {
        if (view == null) return
        val bb = visibleBounds() ?: return
        val n = bb[0]; val s = bb[1]
        val e = bb[2].coerceAtMost(180.0); val w = bb[3].coerceAtLeast(-180.0)
        if (n <= s || e <= w) return
        val spec = GridSpec.forView(n, s, e, w)
        val layer = Layer.entries[vm.prefs.mapLayer.coerceIn(0, 3)]
        val needMarine = layer == Layer.WAVE || layer == Layer.TEMP
        val current = grid?.data?.let { GridSpec.fromGrid(it) }
        val fresh = grid?.let { System.currentTimeMillis() - it.fetchedAt < 3 * WeatherRepository.HOUR } ?: false
        val hasMarine = grid?.data?.hasMarine == true
        if (!force && fresh && current != null && current.covers(spec, n, s, e, w) && (!needMarine || hasMarine)) return
        if (!force && loadingKey == spec.key + needMarine) return

        loadJob?.cancel()
        loadingKey = spec.key + needMarine
        controls?.progress?.visibility = View.VISIBLE
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val res = runCatching { vm.repo.grid(spec, force, needMarine) }
            // Chargement annulé par un nouveau déplacement : ce n'est pas une erreur, le suivant prend le relais.
            if (res.exceptionOrNull() is kotlinx.coroutines.CancellationException) return@launch
            res.getOrNull()?.let {
                grid = it
                vm.prefs.lastGridKey = spec.key
                setupSlider(); render()
            }
            res.exceptionOrNull()?.let { e ->
                val quota = e.message?.contains("429") == true
                val msg = if (quota) "Quota Open-Meteo du jour atteint : cette zone sera chargée après minuit (UTC)"
                else "Zone non chargée : pas de réseau"
                controls?.updated?.text = if (quota) "Quota du jour atteint" else "Zone non chargée (hors-ligne)"
                if (msg != lastError) { lastError = msg; (activity as? MainActivity)?.snack(msg) }
            } ?: run { lastError = null }
            loadingKey = null
            controls?.progress?.visibility = View.GONE
        }
    }

    /** Recale le curseur sur l'heure choisie (ou maintenant) dans le nouvel axe de temps. */
    private fun setupSlider() {
        val c = controls ?: return
        val g = grid?.data ?: return
        if (g.time.size < 2) return
        val max = ((g.time.size - 1) * 3).toFloat()
        val target = selectedTime.takeIf { it > 0 && it >= g.time.first() && it <= g.time.last() } ?: Fmt.nowSec()
        val idx = g.time.indices.minByOrNull { kotlin.math.abs(g.time[it] - target) } ?: 0
        c.slider.valueTo = max
        c.slider.value = (idx * 3).toFloat().coerceIn(0f, max)
        // Graduation alignée sur la piste du curseur (marges internes du Slider Material)
        c.timeScale.setTimes(g.time)
        c.slider.post {
            val s = controls?.slider ?: return@post
            controls?.timeScale?.setInsets(s.paddingLeft + s.trackSidePadding, s.paddingRight + s.trackSidePadding)
        }
    }

    private fun render() {
        val c = controls ?: return
        val layer = Layer.entries[vm.prefs.mapLayer.coerceIn(0, 3)]
        if (layer == Layer.WIND) c.legend.set(layer.scale, Units.wind.label) { Units.n(it) }
        else c.legend.set(layer.scale, layer.unit)
        val loaded = grid
        val g = loaded?.data
        if (g == null || g.time.isEmpty()) {
            showField(null, 0, layer)
            c.timeLabel.text = "Carte en attente de données"
            c.updated.text = ""
            return
        }
        val step = (c.slider.value / 3).toInt().coerceIn(0, g.time.size - 1)
        showField(g, step, layer)
        val t = g.time[step]
        c.timeLabel.text = "${Fmt.dayShort(t)} · ${Fmt.h(t)}"
        c.updated.text = "MAJ ${Fmt.ago(loaded.fetchedAt)}" + if (loaded.error != null) " · hors-ligne" else ""
        updateGale(g)
    }

    /** Estimation d'un avis de vent fort sur 24 h, mer uniquement (points où la houle existe). */
    private fun updateGale(g: Grid) {
        val c = controls ?: return
        val now = Fmt.nowSec()
        var maxW = 0.0; var at = 0L; var dir = Double.NaN
        for (k in g.time.indices) {
            if (g.time[k] < now - 5400 || g.time[k] > now + 24 * 3600) continue
            for (p in g.wind[k].indices) {
                val w = g.wind[k][p]
                // Avec les données de mer, on ne garde que les points en mer (la houle y existe)
                if (w.isNaN() || (g.hasMarine && g.wave[k][p].isNaN())) continue
                if (w > maxW) { maxW = w; at = g.time[k]; dir = g.windDir[k][p] }
            }
        }
        val f = Nav.beaufort(maxW)
        if (f >= 7 && !galeDismissed) {
            val kind = if (f >= 8) "Coup de vent" else "Vent fort"
            c.galeText.text = "⚠ $kind possible au large (zone affichée) : jusqu'à ${if (Units.wind == fr.spotmarine.util.WindUnit.BFT) "F$f" else "${Units.w(maxW)} (F$f)"} de ${Nav.cardinal(dir)}, " +
                "${Fmt.dayShort(at).lowercase()} ${Fmt.h(at)}. Estimation modèle — consultez le BMS côtier Météo-France."
            c.galeBanner.visibility = View.VISIBLE
        } else {
            c.galeBanner.visibility = View.GONE
        }
    }
}
