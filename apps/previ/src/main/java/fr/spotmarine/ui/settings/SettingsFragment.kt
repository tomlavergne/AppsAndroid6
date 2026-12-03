package fr.spotmarine.ui.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.spotmarine.BuildConfig
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.R
import fr.spotmarine.data.Api
import fr.spotmarine.databinding.FragmentSettingsBinding
import fr.spotmarine.util.Fmt
import fr.suite.core.ui.Accent
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode
import fr.spotmarine.util.Units
import fr.spotmarine.util.WindUnit
import kotlinx.coroutines.launch

/** Onglet Réglages : unités, prévisions, spots, données & carte, sources. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private val vm: MainViewModel by activityViewModels()
    private var b: FragmentSettingsBinding? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentSettingsBinding.bind(view)
        this.b = b
        val p = vm.prefs

        // --- Apparence --- (setDefaultNightMode recrée l'écran avec les nouvelles couleurs)
        val themeButtons = listOf(b.tDark, b.tLight, b.tSystem)
        b.themeGroup.check(themeButtons[p.theme.ordinal].id)
        b.themeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val mode = ThemeMode.entries[themeButtons.indexOfFirst { it.id == id }]
            if (mode == p.theme) return@addOnButtonCheckedListener
            p.theme = mode
            Theme.apply(mode)
        }

        // Couleur d'accent, comme dans les autres apps de la suite : l'écran est recréé avec la nouvelle couleur
        val accent = Accent.of(p.accent)
        b.accentValue.text = accent.label
        b.accentRow.setOnClickListener {
            val ctx = requireContext()
            val items = Accent.all.map { a ->
                android.text.SpannableString("●  ${a.label}").apply {
                    setSpan(android.text.style.ForegroundColorSpan(ctx.getColor(a.color)), 0, 1, 0)
                    setSpan(android.text.style.RelativeSizeSpan(1.4f), 0, 1, 0)
                }
            }.toTypedArray<CharSequence>()
            com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle("Couleur d'accent")
                .setSingleChoiceItems(items, Accent.all.indexOf(accent)) { d, i ->
                    d.dismiss()
                    if (Accent.all[i].key != p.accent) {
                        p.accent = Accent.all[i].key
                        requireActivity().recreate()
                    }
                }
                .show()
        }

        // --- Unités ---
        val unitButtons = listOf(b.uKts, b.uKmh, b.uMs, b.uBft)
        b.unitGroup.check(unitButtons[p.windUnit.ordinal].id)
        b.unitGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val u = WindUnit.entries[unitButtons.indexOfFirst { it.id == id }]
            p.windUnit = u
            Units.wind = u
            vm.settingsChanged()
        }

        // --- Prévisions ---
        val modelButtons = listOf(b.mEcmwf, b.mArome, b.mGfs)
        b.modelGroup.check(modelButtons[Api.MODELS.indexOfFirst { it.id == p.model }.coerceAtLeast(0)].id)
        b.modelGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.model = Api.MODELS[modelButtons.indexOfFirst { it.id == id }].id
            vm.settingsChanged()
        }
        val stepButtons = listOf(b.s1, b.s2, b.s3)
        b.stepGroup.check(stepButtons[p.forecastStep - 1].id)
        b.stepGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            p.forecastStep = stepButtons.indexOfFirst { it.id == id } + 1
            vm.settingsChanged()
        }
        b.hideNight.isChecked = p.hideNight
        b.hideNight.setOnCheckedChangeListener { _, on -> p.hideNight = on; vm.settingsChanged() }

        // --- Spots ---
        b.manageSpots.setOnClickListener {
            if (parentFragmentManager.findFragmentByTag("spots") == null) SpotsSheet().show(parentFragmentManager, "spots")
        }

        // --- Données & carte ---
        b.vectorMap.isChecked = p.vectorMap
        b.vectorMap.setOnCheckedChangeListener { _, on ->
            if (on == p.vectorMap) return@setOnCheckedChangeListener
            p.vectorMap = on
            (activity as? MainActivity)?.swapMap(select = false)
        }
        b.wifiOnly.isChecked = p.wifiOnly
        b.wifiOnly.setOnCheckedChangeListener { _, on -> p.wifiOnly = on }
        b.cacheDownload.setOnClickListener {
            (activity as? MainActivity)?.cacheAll { updateCache() }
        }
        b.cacheClear.setOnClickListener {
            vm.repo.clear()
            updateCache()
            (activity as? MainActivity)?.snack("Cache vidé")
        }

        b.about.text = "Prévisions ${BuildConfig.VERSION_NAME}\n\n" +
            "• Vent, températures, pression : Open-Meteo (ECMWF, Météo-France AROME, NOAA GFS).\n" +
            "• Houle, T° de l'eau : Open-Meteo Marine.\n" +
            "• Marées : calcul harmonique (marégraphe de Brest, UHSLC) calé sur les annuaires SHOM ; " +
            "hors des ports bretons, modèle Open-Meteo (≈).\n" +
            "• Carte vectorielle : MapLibre, © OpenStreetMap, OpenFreeMap. Carte classique : Esri.\n\n" +
            "Usage personnel. Les marées et avis de vent fort sont des estimations : " +
            "ne pas utiliser pour la navigation, consulter le SHOM et les BMS Météo-France."

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.favoritesVersion.collect { updateSpots() }
            }
        }
        updateCache()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) { updateCache(); updateSpots() }
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    private fun updateSpots() {
        val n = vm.prefs.favorites.size
        b?.spotsSummary?.text = "$n favori${if (n > 1) "s" else ""} · nom, orientation de la plage, port de marée, ordre"
    }

    private fun updateCache() {
        b?.cacheSize?.text = "${Fmt.bytes(vm.repo.cacheBytes())} stockés · prévisions, houle et marées des favoris pour ~48 h sans réseau"
    }
}
