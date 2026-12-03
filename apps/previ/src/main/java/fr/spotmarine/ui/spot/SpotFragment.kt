package fr.spotmarine.ui.spot

import fr.suite.core.ui.Theme
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.R
import fr.spotmarine.data.Api
import fr.spotmarine.data.Forecast
import fr.spotmarine.data.Loaded
import fr.spotmarine.data.Marine
import fr.spotmarine.data.Spot
import fr.spotmarine.data.indexAt
import fr.spotmarine.databinding.CardMetricBinding
import fr.spotmarine.databinding.FragmentSpotBinding
import fr.spotmarine.ui.alerts.AlertEditorSheet
import fr.spotmarine.ui.forecast.ForecastAdapter
import fr.spotmarine.ui.forecast.Row
import fr.spotmarine.util.ColorScale
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Nav
import fr.spotmarine.util.Sky
import fr.spotmarine.util.Tide
import fr.spotmarine.util.TideSeries
import fr.spotmarine.util.Tides
import fr.spotmarine.util.Units
import fr.spotmarine.util.WindRelation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Onglet Spot : conditions et prévisions réunies. Le haut de l'écran (cadran, houle, marée, températures,
 * pression, courbe de marée) montre « maintenant » ou l'heure touchée dans le tableau des prévisions.
 */
class SpotFragment : Fragment(R.layout.fragment_spot) {
    private val vm: MainViewModel by activityViewModels()
    private var b: FragmentSpotBinding? = null
    private var job: Job? = null

    /** Meilleur modèle Open-Meteo : conditions « maintenant ». */
    private var fcBest: Loaded<Forecast>? = null
    /** Modèle choisi (ECMWF / AROME / GFS) : tableau et heures sélectionnées. */
    private var fcModel: Loaded<Forecast>? = null
    private var mar: Loaded<Marine>? = null
    private var tide: TideSeries? = null

    /** Heure affichée en haut (epoch s), null = maintenant. */
    private var selected: Long? = null
    private var day = 0
    private var lastSpotId: String? = null
    private val adapter = ForecastAdapter { row -> onRowTapped(row) }

    private val modelButtons get() = b?.let { listOf(it.m0, it.m1, it.m2) } ?: emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentSpotBinding.bind(view)
        this.b = b
        val ctx = requireContext()
        b.swipe.setColorSchemeColors(fr.suite.core.ui.Accent.primary(ctx))
        b.swipe.setProgressBackgroundColorSchemeColor(ContextCompat.getColor(ctx, R.color.surface_high))
        b.swipe.setOnRefreshListener { load(vm.spot.value, true) }
        b.notifyBtn.setOnClickListener {
            AlertEditorSheet.newInstance(spotId = vm.spot.value.id).show(parentFragmentManager, "editor")
        }
        b.nowBtn.setOnClickListener { selectNow() }
        b.swell.title.text = "Houle"
        b.tide.title.text = "Marée"
        b.temps.title.text = "Températures"
        b.pressure.title.text = "Pression & UV"

        // --- Tableau des prévisions ---
        b.list.layoutManager = LinearLayoutManager(ctx)
        b.list.adapter = adapter
        b.models.check(modelButtons[modelIndex()].id)
        b.models.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val idx = modelButtons.indexOfFirst { it.id == id }
            if (Api.MODELS[idx].id == vm.prefs.model) return@addOnButtonCheckedListener
            vm.prefs.model = Api.MODELS[idx].id
            load(vm.spot.value, false)
        }
        b.offlineBtn.setOnClickListener { (activity as? MainActivity)?.cacheAll() }
        val now = Fmt.nowSec()
        for (k in 0 until 5) {
            val label = when (k) { 0 -> "Auj."; 1 -> "Demain"; else -> Fmt.dayShort(Fmt.dayStart(now, k)) }
            b.days.addTab(b.days.newTab().setText(label))
        }
        b.days.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { day = tab.position; renderTable() }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.spot.collect { s ->
                    if (s.id != lastSpotId) { selected = null; lastSpotId = s.id }
                    load(s, false)
                }
            }
        }
        // Réglages (unités, modèle par défaut, pas horaire, nuit) ou spot modifié (orientation, port)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.settingsVersion.combine(vm.favoritesVersion) { a, c -> a + c }.collect {
                    val wanted = modelButtons.getOrNull(modelIndex())?.id
                    if (wanted != null && b.models.checkedButtonId != wanted) {
                        b.models.check(wanted)
                        load(vm.spot.value, false)
                    } else renderAll()
                }
            }
        }
    }

    private fun modelIndex() = Api.MODELS.indexOfFirst { it.id == vm.prefs.model }.coerceAtLeast(0)

    override fun onHiddenChanged(hidden: Boolean) {
        // Rafraîchit en revenant sur l'onglet si les données ont plus d'une heure (le dépôt gère le TTL).
        if (!hidden && b != null) load(vm.spot.value, false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        b = null
    }

    private fun load(spot: Spot, force: Boolean) {
        val model = vm.prefs.model
        job?.cancel()
        job = viewLifecycleOwner.lifecycleScope.launch {
            fcBest = vm.repo.peekForecast(spot, Api.BEST)
            fcModel = vm.repo.peekForecast(spot, model)
            mar = vm.repo.peekMarine(spot)
            renderAll()
            b?.swipe?.isRefreshing = true
            b?.progress?.visibility = View.VISIBLE
            runCatching { vm.repo.forecast(spot, Api.BEST, force) }.getOrNull()?.let { fcBest = it }
            runCatching { vm.repo.forecast(spot, model, force) }.getOrNull()?.let { fcModel = it }
            runCatching { vm.repo.marine(spot, force) }.getOrNull()?.let { mar = it }
            renderAll()
            b?.swipe?.isRefreshing = false
            b?.progress?.visibility = View.GONE
        }
    }

    // --- Sélection d'une heure ---

    private fun onRowTapped(r: Row) {
        selected = if (selected == r.time) null else r.time
        renderTop()
        adapter.selected = selected
        // Si le résumé est sorti de l'écran, on y remonte pour montrer l'heure choisie.
        val b = b ?: return
        if (b.scroll.scrollY > b.windCard.top) b.scroll.smoothScrollTo(0, 0)
    }

    private fun selectNow() {
        selected = null
        adapter.selected = null
        b?.days?.getTabAt(0)?.select()
        renderTop()
    }

    // --- Rendu ---

    private fun renderAll() {
        val now = Fmt.nowSec()
        tide = Tides.forSpot(vm.spot.value, mar?.data, Fmt.dayStart(now, -1), Fmt.dayStart(now, 6))
        renderStatus()
        renderTop()
        renderTable()
    }

    private fun renderStatus() {
        val b = b ?: return
        val ctx = requireContext()
        val f = fcBest ?: fcModel
        val m = mar
        if (f == null && m == null) {
            b.status.text = "Aucune donnée en cache — connexion requise"
            b.status.setTextColor(ContextCompat.getColor(ctx, R.color.warn))
        } else {
            val at = f?.fetchedAt ?: m!!.fetchedAt
            val offline = f?.error != null || m?.error != null
            b.status.text = "Mis à jour ${Fmt.ago(at)}" + if (offline) " · hors-ligne" else ""
            b.status.setTextColor(ContextCompat.getColor(ctx, if (offline) R.color.warn else R.color.muted))
        }
        val model = Api.MODELS.getOrNull(modelIndex()) ?: Api.MODELS[0]
        b.modelInfo.text = model.label + " · " + model.detail +
            (fcModel?.let { " · ${Fmt.ago(it.fetchedAt)}" + if (it.error != null) " (hors-ligne)" else "" } ?: "")
    }

    /** Résumé en haut : maintenant (conditions actuelles) ou l'heure sélectionnée (prévision du modèle choisi). */
    private fun renderTop() {
        val b = b ?: return
        val ctx = requireContext()
        val spot = vm.spot.value
        val now = Fmt.nowSec()
        val sel = selected
        val t = sel ?: now

        // Ligne « heure affichée »
        b.nowBtn.visibility = if (sel == null) View.GONE else View.VISIBLE
        b.selLabel.text = if (sel == null) "Maintenant" else {
            val model = Api.MODELS.getOrNull(modelIndex())?.label ?: ""
            "${Fmt.dayShort(sel)} · ${Fmt.h(sel)} — prévision $model"
        }
        b.selLabel.setTextColor(if (sel == null) ContextCompat.getColor(ctx, R.color.on_bg) else fr.suite.core.ui.Accent.primary(ctx))

        // --- Vent et ciel ---
        var wind = Double.NaN; var gust = Double.NaN; var dir = Double.NaN
        var temp = Double.NaN; var apparent = Double.NaN; var code = -1; var isDay = true
        var press = Double.NaN; var press3 = Double.NaN; var uv = Double.NaN
        // Maintenant : meilleur modèle (et valeurs « current » si fraîches) ; heure choisie : modèle du tableau
        val fc = (if (sel == null) fcBest ?: fcModel else fcModel ?: fcBest)?.data
        if (fc != null) {
            val i = fc.time.indexAt(t)
            val cur = fc.current
            if (sel == null && cur != null && abs(cur.time - now) < 5400) {
                wind = cur.wind; gust = cur.gust; dir = cur.dir; temp = cur.temp
                apparent = cur.apparent; code = cur.code; isDay = cur.isDay; press = cur.pressure
            } else if (i >= 0) {
                wind = fc.wind[i]; gust = fc.gust[i]; dir = fc.dir[i]; temp = fc.temp[i]
                apparent = fc.apparent[i]; code = if (fc.code[i].isNaN()) -1 else fc.code[i].toInt()
                isDay = fc.isDay[i] != 0.0; press = fc.pressure[i]
            }
            if (i >= 3) press3 = fc.pressure[i - 3]
            if (i >= 0) uv = fc.uv[i]
        }
        b.dial.setData(wind, gust, dir, spot.facing)
        b.windValue.text = Units.w(wind)
        b.windValue.setTextColor(
            // Texte coloré selon la force du vent en mode sombre seulement (les jaunes sont illisibles sur fond clair)
            if (wind.isNaN() || wind < 8 || !Theme.isDark(ctx)) ContextCompat.getColor(ctx, if (wind.isNaN()) R.color.muted else R.color.on_bg)
            else ColorScale.WIND.color(wind),
        )
        b.gustValue.text = "Rafales ${Units.w(gust)}"
        b.dirValue.text = if (dir.isNaN()) "—" else "${Fmt.int(Nav.norm(dir))}° ${Nav.cardinal(dir)}\nForce ${Nav.beaufort(wind)} Beaufort"
        val rel = if (dir.isNaN()) null else Nav.relation(dir, spot.facing)
        b.relation.visibility = if (rel == null) View.GONE else View.VISIBLE
        if (rel != null) {
            b.relation.text = rel.label
            val bg = when (rel) {
                WindRelation.SIDE, WindRelation.SIDE_ON -> R.color.good
                WindRelation.ONSHORE, WindRelation.SIDE_OFF -> R.color.warn
                WindRelation.OFFSHORE -> R.color.danger
            }
            b.relation.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bg))
            b.relation.setTextColor(ContextCompat.getColor(ctx, R.color.bg))
        }
        if (code >= 0) {
            b.sky.text = Sky.label(code)
            b.sky.setCompoundDrawablesWithIntrinsicBounds(Sky.icon(code, isDay), 0, 0, 0)
        } else {
            b.sky.text = ""
            b.sky.setCompoundDrawables(null, null, null, null)
        }

        // --- Houle ---
        val m = mar?.data
        var waveH = Double.NaN; var waveP = Double.NaN; var waveD = Double.NaN; var sst = Double.NaN
        if (m != null) {
            val fresh = (mar?.fetchedAt ?: 0) > System.currentTimeMillis() - 90 * 60_000
            val j = m.time.indexAt(t)
            if (sel == null && fresh && !m.curWaveH.isNaN()) {
                waveH = m.curWaveH; waveP = m.curWaveP; waveD = m.curWaveDir; sst = m.curSst
            } else if (j >= 0) {
                waveH = m.waveH[j]; waveP = m.waveP[j]; waveD = m.waveDir[j]; sst = m.sst[j]
            }
        }
        metric(b.swell, if (waveH.isNaN()) "—" else "${Fmt.one(waveH)} m",
            "${Fmt.int(waveP)} s · ${Nav.cardinal(waveD)} ${if (waveD.isNaN()) "" else Fmt.int(Nav.norm(waveD)) + "°"}",
            "Plan d'eau : ${if (rel == null) "—" else Nav.seaState(wind, gust, rel)}", null)

        // --- Marée à l'heure affichée ---
        val dayStart = Fmt.dayStart(t)
        val ts = tide
        b.tideTitle.text = when {
            ts?.port != null -> "Marée · ${Fmt.dayShort(t)} · ${ts.port.name}"
            ts != null -> "Marée · ${Fmt.dayShort(t)} · modèle (≈)"
            else -> "Marée"
        }
        if (ts != null) {
            val ev = ts.events
            val nextHigh = ev.firstOrNull { it.high && it.time > t }
            val nextLow = ev.firstOrNull { !it.high && it.time > t }
            val coef = ts.coefficient(dayStart, dayStart + 86400)
            val range = Tide.range(ev, dayStart, dayStart + 86400)
            metric(b.tide,
                when (Tide.rising(ev, t)) { true -> "Montante ↗"; false -> "Descendante ↘"; null -> "—" },
                "Coef ${if (ts.official) "" else "≈ "}${coef ?: "—"}",
                listOfNotNull(nextHigh, nextLow).sortedBy { it.time } // la plus proche d'abord
                    .joinToString(" · ") { (if (it.high) "PM " else "BM ") + Fmt.hm(it.time) },
                "Marnage ${range?.let { Fmt.one(it) } ?: "—"} m")
            b.tideChart.setData(ts.time, ts.h, ev, dayStart, dayStart + 86400, t, if (sel == null) "Ici" else "")
        } else {
            metric(b.tide, "—", "Données de marée indisponibles", null, null)
            b.tideChart.setData(LongArray(0), DoubleArray(0), emptyList(), dayStart, dayStart + 86400, t)
        }

        metric(b.temps, "Eau ${Fmt.int(sst)}°", "Air ${Fmt.int(temp)}°", "Ressenti ${Fmt.int(apparent)}°", null)
        val trend = if (press.isNaN() || press3.isNaN()) Double.NaN else press - press3
        val arrow = when { trend.isNaN() -> ""; trend > 0.5 -> " ↗"; trend < -0.5 -> " ↘"; else -> " →" }
        metric(b.pressure, "${Fmt.int(press)} hPa$arrow",
            if (trend.isNaN()) "Tendance —" else "${if (trend >= 0) "+" else ""}${Fmt.one(trend)} hPa / 3 h",
            "UV ${Fmt.int(uv)}", null)
    }

    /** Tableau horaire du jour choisi (modèle choisi, pas et nuit selon les réglages). */
    private fun renderTable() {
        val b = b ?: return
        val f = fcModel?.data
        if (f == null) {
            adapter.rows = emptyList()
            b.empty.visibility = View.VISIBLE
            b.empty.text = "Pas encore de prévisions pour ce spot.\nConnexion requise au premier chargement."
            return
        }
        val now = Fmt.nowSec()
        val start = Fmt.dayStart(now, day)
        val m = mar?.data
        val events = tide?.events ?: emptyList()
        val step = vm.prefs.forecastStep * 3600L
        val hideNight = vm.prefs.hideNight
        val rows = ArrayList<Row>()
        var t = start
        while (t < start + 86400) {
            if (hideNight && Fmt.hourOfDay(t) !in 6..22) { t += step; continue }
            val i = indexOf(f.time, t)
            val j = m?.let { indexOf(it.time, t) }
            val code = if (i != null) f.code[i] else Double.NaN
            // PM/BM dans le pas : [t - pas/2, t + pas/2)
            val ev = events.firstOrNull { it.time >= t - step / 2 && it.time < t + step / 2 }
            val (tideTxt, strong) = when {
                ev != null -> (if (ev.high) "PM " else "BM ") + Fmt.hm(ev.time) to true
                events.isNotEmpty() -> when (Tide.rising(events, t)) {
                    true -> "↗" to false
                    false -> "↘" to false
                    null -> "—" to false
                }
                else -> "—" to false
            }
            rows += Row(
                time = t,
                skyIcon = if (code.isNaN()) 0 else Sky.icon(code.toInt(), i?.let { f.isDay[it] != 0.0 } ?: true),
                wind = i?.let { f.wind[it] } ?: Double.NaN,
                gust = i?.let { f.gust[it] } ?: Double.NaN,
                dir = i?.let { f.dir[it] } ?: Double.NaN,
                waveH = j?.let { m.waveH[it] } ?: Double.NaN,
                waveP = j?.let { m.waveP[it] } ?: Double.NaN,
                tide = tideTxt, tideStrong = strong,
                past = t + step <= now,
            )
            t += step
        }
        adapter.selected = selected
        adapter.rows = rows
        val allMissing = rows.all { it.wind.isNaN() }
        b.empty.visibility = if (allMissing) View.VISIBLE else View.GONE
        if (allMissing) b.empty.text = "Ce jour est au-delà de l'horizon du modèle choisi.\nEssayez ECMWF ou GFS."
    }

    private fun indexOf(time: LongArray, t: Long): Int? {
        for (k in time.indices) if (abs(time[k] - t) < 1800) return k
        return null
    }

    private fun metric(m: CardMetricBinding, value: String, l1: String?, l2: String?, l3: String?) {
        m.value.text = value
        listOf(m.line1 to l1, m.line2 to l2, m.line3 to l3).forEach { (tv, s) ->
            tv.text = s ?: ""
            tv.visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
        }
    }
}
