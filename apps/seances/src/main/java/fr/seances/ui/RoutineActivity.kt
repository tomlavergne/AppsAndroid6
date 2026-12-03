package fr.seances.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.data.ExType
import fr.seances.data.RoutineItem
import fr.seances.databinding.ActivityRoutineBinding
import fr.seances.databinding.ItemRoutineExerciseBinding
import fr.seances.stats.Fmt
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Création ou modification d'un programme : nom, exercices, séries × cible, ordre. */
class RoutineActivity : AppCompatActivity() {
    private lateinit var b: ActivityRoutineBinding
    private val app get() = App.instance
    private var id = 0L
    private val items = ArrayList<RoutineItem>()
    private var dirty = false
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityRoutineBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        id = intent.getLongExtra(EXTRA_ID, 0)
        val routine = app.store.routines.value.firstOrNull { it.id == id }
        b.title.text = if (routine == null) "Nouveau programme" else "Programme"
        b.delete.visibility = if (routine == null) View.GONE else View.VISIBLE
        if (savedInstanceState == null && routine != null) {
            b.name.setText(routine.name)
            items += routine.items
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter

        b.back.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        b.save.setOnClickListener { save() }
        b.add.setOnClickListener {
            Dialogs.pickExercise(this, "Ajouter un exercice") { e ->
                items += RoutineItem(e.id, if (e.type == ExType.STRETCH) 1 else 3, if (e.type.timed) e.seconds.takeIf { it > 0 } ?: 30 else 10)
                dirty = true
                adapter.notifyItemInserted(items.size - 1)
                b.list.scrollToPosition(items.size - 1)
            }
        }
        b.delete.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer ce programme ?")
                .setMessage("Les séances déjà faites restent dans l'historique.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer") { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { app.store.deleteRoutine(id) }
                        finish()
                    }
                }
                .show()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!dirty && b.name.text.toString() == (routine?.name ?: "")) { finish(); return }
                MaterialAlertDialogBuilder(this@RoutineActivity)
                    .setTitle("Enregistrer les modifications ?")
                    .setNegativeButton("Ne pas enregistrer") { _, _ -> finish() }
                    .setPositiveButton("Enregistrer") { _, _ -> save() }
                    .show()
            }
        })
    }

    private fun save() {
        val name = b.name.text.toString().trim()
        if (name.isEmpty()) { b.name.error = "Donne un nom au programme"; return }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { app.store.saveRoutine(id, name, items.toList()) }
            finish()
        }
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.VH>() {
        inner class VH(val v: ItemRoutineExerciseBinding) : RecyclerView.ViewHolder(v.root)

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRoutineExerciseBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: VH, position: Int) {
            val item = items[position]
            val e = app.store.exercise(item.exercise)
            val timed = e?.type?.timed == true
            h.v.name.text = e?.name ?: "Exercice supprimé"
            h.v.muscle.text = listOfNotNull(e?.muscle, e?.type?.label).joinToString(" · ")
            h.v.sets.text = item.sets.toString()
            h.v.targetLabel.text = if (timed) "Durée" else "Rép."
            h.v.target.text = if (timed) Fmt.duration(item.target) else item.target.toString()
            fun update(f: (RoutineItem) -> RoutineItem) {
                val p = h.bindingAdapterPosition
                if (p == RecyclerView.NO_POSITION) return
                items[p] = f(items[p]); dirty = true; notifyItemChanged(p)
            }
            val step = if (timed) 5 else 1
            h.v.setsMinus.setOnClickListener { update { it.copy(sets = (it.sets - 1).coerceAtLeast(1)) } }
            h.v.setsPlus.setOnClickListener { update { it.copy(sets = (it.sets + 1).coerceAtMost(20)) } }
            h.v.targetMinus.setOnClickListener { update { it.copy(target = (it.target - step).coerceAtLeast(1)) } }
            h.v.targetPlus.setOnClickListener { update { it.copy(target = it.target + step) } }
            h.v.up.setOnClickListener { move(h.bindingAdapterPosition, -1) }
            h.v.down.setOnClickListener { move(h.bindingAdapterPosition, 1) }
            h.v.remove.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) { items.removeAt(p); dirty = true; notifyItemRemoved(p) }
            }
        }

        private fun move(p: Int, dir: Int) {
            val q = p + dir
            if (p == RecyclerView.NO_POSITION || q !in items.indices) return
            items.add(q, items.removeAt(p)); dirty = true
            notifyItemMoved(p, q)
            notifyItemChanged(p); notifyItemChanged(q)
        }
    }

    companion object {
        const val EXTRA_ID = "id"
    }
}
