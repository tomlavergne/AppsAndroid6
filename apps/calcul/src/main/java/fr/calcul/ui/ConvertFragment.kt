package fr.calcul.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.calcul.App
import fr.calcul.data.Format
import fr.calcul.data.Measure
import fr.calcul.data.Units
import fr.calcul.databinding.FragmentConvertBinding
import fr.calcul.databinding.ItemUnitBinding

/** Convertisseur : une valeur dans une unité, et son équivalent dans toutes les autres de la catégorie. */
class ConvertFragment : Fragment() {
    private var _b: FragmentConvertBinding? = null
    private val b get() = _b!!
    private val prefs get() = App.instance.prefs

    private var category = 0
    private var unit = 0
    private val units: List<Measure> get() = Units.categories[category].units

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentConvertBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        category = prefs.convCategory.coerceIn(0, Units.categories.size - 1)
        Units.categories.forEachIndexed { i, c ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                text = c.name
                isCheckable = true
                isChecked = i == category
                setOnClickListener { selectCategory(i) }
            }
            b.categories.addView(chip)
        }
        b.value.setText(prefs.convValue)
        b.value.doAfterTextChanged { prefs.convValue = it?.toString().orEmpty(); refresh() }
        b.unit.setOnClickListener { chooseUnit() }
        selectCategory(category)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun selectCategory(i: Int) {
        category = i
        prefs.convCategory = i
        val c = Units.categories[i]
        unit = prefs.convUnit(i, c.default).coerceIn(0, c.units.size - 1)
        refresh()
    }

    private fun chooseUnit() {
        MaterialAlertDialogBuilder(requireContext()).setTitle("Convertir depuis")
            .setSingleChoiceItems(units.map { "${it.name} (${it.symbol})" }.toTypedArray(), unit) { d, i ->
                d.dismiss()
                setUnit(i)
            }.show()
    }

    private fun setUnit(i: Int) {
        unit = i
        prefs.setConvUnit(category, i)
        refresh()
    }

    private fun refresh() {
        val from = units[unit]
        b.unit.text = from.symbol
        b.unit.contentDescription = "Unité : ${from.name}"
        val v = Format.parse(b.value.text?.toString().orEmpty())
        b.list.removeAllViews()
        units.forEachIndexed { i, u ->
            if (i == unit) return@forEachIndexed
            val row = ItemUnitBinding.inflate(layoutInflater, b.list, true)
            row.name.text = "${u.name} (${u.symbol})"
            val result = v?.let { Units.convert(it, from, u) }
            row.amount.text = result?.let { Format.number(it) } ?: "—"
            row.root.setOnClickListener {
                // Cette ligne devient l'unité de départ, avec sa valeur.
                result?.let { r -> b.value.setText(Format.plain(r).replace('−', '-')) }
                b.value.setSelection(b.value.text?.length ?: 0)
                setUnit(i)
            }
            row.root.setOnLongClickListener {
                result?.let { r -> copy(Format.plain(r) + " " + u.symbol) }
                true
            }
        }
    }

    private fun copy(text: String) {
        val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Conversion", text))
        Toast.makeText(requireContext(), "Copié : $text", Toast.LENGTH_SHORT).show()
    }
}
