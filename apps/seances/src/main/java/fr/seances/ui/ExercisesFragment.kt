package fr.seances.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import fr.seances.App
import fr.seances.MainActivity
import fr.seances.R
import fr.seances.data.ExType
import fr.seances.databinding.FragmentExercisesBinding
import kotlinx.coroutines.launch

/** Onglet Exercices : la bibliothèque groupée par muscle, recherche, filtre par type, ajout. */
class ExercisesFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentExercisesBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val adapter = RowAdapter()
    private var type: ExType? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentExercisesBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        (listOf<ExType?>(null) + ExType.entries).forEach { t ->
            b.filters.addView((layoutInflater.inflate(R.layout.chip_choice, b.filters, false) as Chip).apply {
                id = View.generateViewId(); text = t?.label ?: "Tous"; isCheckable = true; isChecked = t == null
                setOnCheckedChangeListener { _, on -> if (on) { type = t; render() } }
            })
        }
        b.searchBtn.setOnClickListener { toggleSearch(b.query.visibility != View.VISIBLE) }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        b.add.setOnClickListener {
            Dialogs.editExercise(requireContext(), null) { e -> app.scope.launch { app.store.saveExercise(e) } }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { app.store.exercises.collect { render() } }
        }
    }

    private fun render() {
        val q = b.query.text.toString()
        val list = app.store.exercises.value.filter { !it.hidden && (type == null || it.type == type) && Dialogs.matches(it, q) }
        adapter.rows = Dialogs.grouped(list) { e ->
            Row(e.name, subtitle = listOfNotNull(e.type.label, if (e.custom) "perso" else null).joinToString(" · ")) {
                startActivity(Intent(requireContext(), ExerciseActivity::class.java).putExtra(ExerciseActivity.EXTRA_ID, e.id))
            }
        }
    }

    private fun toggleSearch(on: Boolean) {
        val imm = requireContext().getSystemService(InputMethodManager::class.java)
        b.query.visibility = if (on) View.VISIBLE else View.GONE
        b.title.visibility = if (on) View.GONE else View.VISIBLE
        b.searchBtn.setIconResource(if (on) R.drawable.ic_close else R.drawable.ic_search)
        if (on) { b.query.requestFocus(); imm?.showSoftInput(b.query, InputMethodManager.SHOW_IMPLICIT) }
        else { b.query.setText(""); imm?.hideSoftInputFromWindow(b.query.windowToken, 0) }
    }

    override fun onBack(): Boolean {
        if (b.query.visibility == View.VISIBLE) { toggleSearch(false); return true }
        return false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
