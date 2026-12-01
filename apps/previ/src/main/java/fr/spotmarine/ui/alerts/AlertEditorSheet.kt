package fr.spotmarine.ui.alerts

import fr.spotmarine.util.Units
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.fragment.app.activityViewModels
import fr.spotmarine.ui.FullScreenSheet
import com.google.android.material.chip.Chip
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.R
import fr.spotmarine.alerts.AlertRule
import fr.spotmarine.alerts.TideReq
import fr.spotmarine.data.Spot
import fr.spotmarine.databinding.SheetAlertEditorBinding
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Nav
import fr.spotmarine.util.WindRelation

class AlertEditorSheet : FullScreenSheet() {
    private val vm: MainViewModel by activityViewModels()
    private var b: SheetAlertEditorBinding? = null
    private lateinit var spots: List<Spot>
    private var spot: Spot? = null
    private var existing: AlertRule? = null
    private val dirChips = ArrayList<Chip>()
    private val tideChips = ArrayList<Chip>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        SheetAlertEditorBinding.inflate(inflater, container, false).also { b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = b!!
        spots = vm.prefs.favorites
        existing = arguments?.getString(ARG_RULE)?.let { id -> vm.prefs.rules.firstOrNull { it.id == id } }
        val r = existing
        spot = spots.firstOrNull { it.id == (r?.spotId ?: arguments?.getString(ARG_SPOT)) } ?: spots.first()

        b.title.text = if (r == null) "Nouvelle alerte" else "Modifier l'alerte"
        b.delete.visibility = if (r == null) View.GONE else View.VISIBLE

        b.spot.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, spots.map { it.name }))
        b.spot.setText(spot!!.name, false)
        b.spot.setOnItemClickListener { _, _, pos, _ ->
            spot = spots[pos]
            if (existing == null) presetDirs()
            updateHint()
        }

        Nav.NAMES8.forEachIndexed { i, name ->
            val chip = layoutInflater.inflate(R.layout.chip_filter, b.dirs, false) as Chip
            chip.text = name
            chip.id = View.generateViewId()
            chip.tag = i
            b.dirs.addView(chip)
            dirChips += chip
        }
        TideReq.entries.forEach { t ->
            val chip = layoutInflater.inflate(R.layout.chip_choice, b.tide, false) as Chip
            chip.text = if (t == TideReq.ANY) "Indifférente" else t.label
            chip.id = View.generateViewId()
            b.tide.addView(chip)
            tideChips += chip
        }

        if (r != null) {
            b.wind.values = listOf(r.minWind.toFloat(), r.maxWind.toFloat())
            dirChips.forEachIndexed { i, c -> c.isChecked = i in r.dirs }
            tideChips[r.tide.ordinal].isChecked = true
            b.weekend.isChecked = r.weekendOnly
            b.evening.isChecked = r.eveningOnly
            b.wave.value = r.minWave.toFloat().coerceIn(0f, 4f)
        } else {
            tideChips[0].isChecked = true
            presetDirs()
        }
        updateHint()

        fun windText() {
            val v = b.wind.values
            b.windLabel.text = "Vent moyen : ${Units.range(v[0].toDouble(), v[1].toDouble())}"
        }
        fun waveText() {
            b.waveLabel.text = if (b.wave.value == 0f) "Houle minimale : aucune" else "Houle minimale : ${Fmt.one(b.wave.value.toDouble())} m"
        }
        windText(); waveText()
        b.wind.addOnChangeListener { _, _, _ -> windText() }
        b.wave.addOnChangeListener { _, _, _ -> waveText() }

        b.cancel.setOnClickListener { dismiss() }
        b.delete.setOnClickListener {
            vm.prefs.rules = vm.prefs.rules.filterNot { it.id == existing?.id }
            vm.rulesVersion.value++
            (activity as? MainActivity)?.updateAlertBadge()
            dismiss()
        }
        b.save.setOnClickListener { save() }
    }

    /** Présélectionne les directions side / side-on pour le spot (les plus sûres en kite / wing / windsurf). */
    private fun presetDirs() {
        val s = spot ?: return
        dirChips.forEachIndexed { i, c ->
            val rel = Nav.relation(i * 45.0, s.facing)
            c.isChecked = rel == WindRelation.SIDE || rel == WindRelation.SIDE_ON
        }
    }

    private fun updateHint() {
        val s = spot ?: return
        b?.dirsHint?.text = "Plage orientée ${Nav.cardinal(s.facing.toDouble())} : vent onshore de ${Nav.cardinal(s.facing.toDouble())}, " +
            "offshore de ${Nav.cardinal(s.facing + 180.0)}."
    }

    private fun save() {
        val b = b ?: return
        val s = spot ?: return
        val dirs = dirChips.filter { it.isChecked }.map { it.tag as Int }.toSet()
        if (dirs.isEmpty()) {
            b.dirsHint.text = "Choisissez au moins une direction."
            b.dirsHint.setTextColor(requireContext().getColor(R.color.danger))
            return
        }
        val v = b.wind.values
        val rule = (existing ?: AlertRule(spotId = s.id)).copy(
            spotId = s.id,
            minWind = v[0].toInt(), maxWind = v[1].toInt(),
            dirs = dirs,
            tide = TideReq.entries[tideChips.indexOfFirst { it.isChecked }.coerceAtLeast(0)],
            weekendOnly = b.weekend.isChecked,
            eveningOnly = b.evening.isChecked,
            minWave = b.wave.value.toDouble(),
            enabled = true,
        )
        val all = vm.prefs.rules
        vm.prefs.rules = if (all.any { it.id == rule.id }) all.map { if (it.id == rule.id) rule else it } else all + rule
        vm.prefs.setNotifiedWindow(rule.id, 0)
        vm.rulesVersion.value++
        (activity as? MainActivity)?.let {
            it.ensureNotificationPermission()
            if (existing == null) { it.openTab(R.id.nav_alerts); it.snack("Alerte créée pour ${s.name}") }
        }
        dismiss()
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    companion object {
        private const val ARG_RULE = "rule"
        private const val ARG_SPOT = "spot"

        fun newInstance(ruleId: String? = null, spotId: String? = null) = AlertEditorSheet().apply {
            arguments = Bundle().apply {
                ruleId?.let { putString(ARG_RULE, it) }
                spotId?.let { putString(ARG_SPOT, it) }
            }
        }
    }
}
