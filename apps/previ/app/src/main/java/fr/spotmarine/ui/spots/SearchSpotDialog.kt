package fr.spotmarine.ui.spots

import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.spotmarine.MainActivity
import fr.spotmarine.R
import fr.spotmarine.data.GeoResult
import fr.spotmarine.data.Spot
import fr.spotmarine.databinding.DialogSearchBinding
import kotlinx.coroutines.launch
import java.util.Locale

/** Recherche d'un lieu (géocodage Open-Meteo), puis choix de l'orientation de la plage. */
object SearchSpotDialog {
    private val FACING = arrayOf(
        "Nord (N)", "Nord-Est (NE)", "Est (E)", "Sud-Est (SE)",
        "Sud (S)", "Sud-Ouest (SO)", "Ouest (O)", "Nord-Ouest (NO)",
    )

    fun show(a: MainActivity) {
        val b = DialogSearchBinding.inflate(LayoutInflater.from(a))
        val dialog = MaterialAlertDialogBuilder(a)
            .setTitle("Ajouter un spot")
            .setView(b.root)
            .setNegativeButton("Fermer", null)
            .setPositiveButton("Rechercher", null)
            .create()

        fun search() {
            val q = b.query.text?.toString()?.trim().orEmpty()
            if (q.length < 2) return
            b.progress.visibility = android.view.View.VISIBLE
            b.message.text = ""
            b.results.removeAllViews()
            a.lifecycleScope.launch {
                val res = runCatching { a.vm.repo.geocode(q) }
                b.progress.visibility = android.view.View.INVISIBLE
                res.onFailure { b.message.text = "Recherche impossible (réseau ?)" }
                res.onSuccess { list ->
                    if (list.isEmpty()) b.message.text = "Aucun résultat"
                    list.forEach { r -> b.results.addView(row(a, r) { dialog.dismiss(); chooseFacing(a, r) }) }
                }
            }
        }

        b.query.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { search() }
            b.query.requestFocus()
        }
        dialog.show()
    }

    private fun row(a: MainActivity, r: GeoResult, onClick: () -> Unit): TextView {
        val d = a.resources.displayMetrics.density
        return TextView(a).apply {
            text = "${r.name}\n${r.detail}"
            setTextColor(ContextCompat.getColor(a, R.color.on_bg))
            textSize = 15f
            setPadding(0, (10 * d).toInt(), 0, (10 * d).toInt())
            val tv = android.util.TypedValue()
            a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
        }
    }

    private fun chooseFacing(a: MainActivity, r: GeoResult) {
        var choice = 6
        MaterialAlertDialogBuilder(a)
            .setTitle("La plage fait face à…")
            .setSingleChoiceItems(FACING, choice) { _, w -> choice = w }
            .setPositiveButton("Ajouter") { _, _ ->
                val id = String.format(Locale.US, "c_%.3f_%.3f", r.lat, r.lon)
                val area = r.detail.substringBefore(",").take(14)
                a.vm.addFavorite(Spot(id, r.name, area, r.lat, r.lon, choice * 45))
                a.snack("${r.name} ajouté aux favoris")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
