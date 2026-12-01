package fr.spotmarine.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.fragment.app.activityViewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.spotmarine.MainViewModel
import fr.spotmarine.data.Spot
import fr.spotmarine.databinding.SheetSpotEditorBinding
import fr.spotmarine.ui.FullScreenSheet
import fr.spotmarine.util.Nav
import fr.spotmarine.util.Tides

/** Édition d'un spot : nom, orientation de la plage, port de référence des marées, suppression. */
class SpotEditorSheet : FullScreenSheet() {
    private val vm: MainViewModel by activityViewModels()
    private var b: SheetSpotEditorBinding? = null
    private lateinit var spot: Spot
    /** Valeurs possibles du menu des ports, dans l'ordre affiché (null = automatique). */
    private val portValues = mutableListOf<String?>()
    private var portIndex = 0

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        SheetSpotEditorBinding.inflate(inflater, container, false).also { b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = b!!
        val found = vm.prefs.favorites.firstOrNull { it.id == arguments?.getString(ARG) }
        if (found == null) { dismiss(); return }
        spot = found

        b.name.setText(spot.name)
        b.facing.value = (Math.round(spot.facing / 5f) * 5f).coerceIn(0f, 355f)
        showFacing(b.facing.value.toInt())
        b.facing.addOnChangeListener { _, v, _ -> showFacing(v.toInt()) }

        // Ports : automatique (avec le port qui serait choisi), modèle Open-Meteo, puis les ports bretons
        val auto = Tides.portFor(spot.copy(tidePort = null))?.name ?: "modèle Open-Meteo, aucun port à moins de 35 km"
        val labels = mutableListOf("Automatique ($auto)", "Modèle Open-Meteo (≈, partout)")
        portValues += listOf(null, Tides.MODEL)
        Tides.ports().filter { !it.estuary }.sortedBy { it.name }.forEach { labels += it.name; portValues += it.id }
        portIndex = portValues.indexOf(spot.tidePort).coerceAtLeast(0)
        b.port.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels))
        b.port.setText(labels[portIndex], false)
        b.port.setOnItemClickListener { _, _, pos, _ -> portIndex = pos }

        b.delete.visibility = if (vm.prefs.favorites.size > 1) View.VISIBLE else View.GONE
        b.delete.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Supprimer ${spot.name} ?")
                .setMessage("Les alertes associées à ce spot seront aussi supprimées.")
                .setPositiveButton("Supprimer") { _, _ -> vm.removeFavorite(spot); dismiss() }
                .setNegativeButton("Annuler", null)
                .show()
        }
        b.cancel.setOnClickListener { dismiss() }
        b.save.setOnClickListener {
            val name = b.name.text?.toString()?.trim().orEmpty().ifEmpty { spot.name }
            vm.updateSpot(spot.copy(name = name, facing = b.facing.value.toInt(), tidePort = portValues[portIndex]))
            dismiss()
        }
    }

    private fun showFacing(deg: Int) {
        val b = b ?: return
        b.facingLabel.text = "Face ${Nav.cardinal(deg.toDouble())} · $deg° — vent onshore de ${Nav.cardinal(deg.toDouble())}, " +
            "offshore de ${Nav.cardinal(deg + 180.0)}"
        b.preview.setData(Double.NaN, Double.NaN, Double.NaN, deg)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    companion object {
        private const val ARG = "spot"
        fun newInstance(id: String) = SpotEditorSheet().apply { arguments = Bundle().apply { putString(ARG, id) } }
    }
}
