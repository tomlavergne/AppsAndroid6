package fr.messages.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.messages.App
import fr.messages.MainActivity
import fr.messages.data.Scheduled
import fr.messages.databinding.FragmentScheduledBinding
import fr.messages.databinding.ItemRowBinding
import fr.messages.schedule.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Envois programmés : modifier le texte ou l'heure, envoyer tout de suite, supprimer. */
class ScheduledFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentScheduledBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val adapter = Adapter { edit(it.first) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentScheduledBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.store.scheduled.collect { list ->
                    val titles = withContext(Dispatchers.IO) { list.map { it to app.contacts.title(it.addresses) } }
                    adapter.items = titles
                    _b?.empty?.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun edit(s: Scheduled) {
        val ctx = requireContext().applicationContext
        val actions = listOf("Envoyer maintenant", "Changer la date", "Modifier le texte", "Supprimer")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(app.contacts.title(s.addresses))
            .setItems(actions.toTypedArray()) { _, i ->
                when (i) {
                    0 -> viewLifecycleOwner.lifecycleScope.launch {
                        val err = withContext(Dispatchers.IO) { Scheduler.sendNow(ctx, s) }
                        main.snack(err ?: "Message envoyé")
                    }
                    1 -> Dialogs.pickDateTime(childFragmentManager, s.at) { at ->
                        app.scope.launch {
                            val updated = s.copy(at = at, failed = false)
                            app.store.saveScheduled(updated)
                            Scheduler.enqueue(ctx, updated)
                        }
                        main.snack("Envoi programmé " + Fmt.due(at))
                    }
                    2 -> Dialogs.input(requireContext(), "Texte du message", s.body, multiline = true, ok = "Enregistrer") { text ->
                        app.scope.launch { app.store.saveScheduled(s.copy(body = text)) }
                    }
                    3 -> MaterialAlertDialogBuilder(requireContext()).setTitle("Supprimer cet envoi programmé ?")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ -> app.scope.launch { Scheduler.delete(ctx, s) } }
                        .show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private class Adapter(private val onClick: (Pair<Scheduled, String>) -> Unit) : RecyclerView.Adapter<Adapter.VH>() {
        class VH(val b: ItemRowBinding) : RecyclerView.ViewHolder(b.root)

        var items: List<Pair<Scheduled, String>> = emptyList()
            set(v) {
                field = v
                @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
            }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: VH, position: Int) {
            val (s, title) = items[position]
            h.b.rowTitle.text = title
            val files = if (s.files.isEmpty()) "" else " · " + (if (s.files.size == 1) "1 pièce jointe" else "${s.files.size} pièces jointes")
            val state = if (s.failed) "Échec — " else ""
            h.b.rowSubtitle.text = state + Fmt.due(s.at).replaceFirstChar { it.uppercase() } + files + "\n" + s.body
            h.itemView.setOnClickListener { onClick(items[h.bindingAdapterPosition]) }
        }
    }
}
