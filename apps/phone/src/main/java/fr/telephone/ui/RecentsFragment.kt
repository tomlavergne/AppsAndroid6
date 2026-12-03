package fr.telephone.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.telephone.App
import fr.telephone.MainActivity
import fr.telephone.R
import fr.suite.core.ui.R as CoreR
import fr.telephone.call.Dialer
import fr.telephone.data.Blocklist
import fr.telephone.data.CallGroup
import fr.telephone.data.CallLogRepo
import fr.telephone.data.DefaultApp
import fr.telephone.data.Grouping
import fr.telephone.data.Phone
import fr.telephone.databinding.FragmentRecentsBinding
import fr.telephone.databinding.ItemCallBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Journal des appels, regroupé, avec le filtre « Manqués ». */
class RecentsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentRecentsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val adapter = Adapter()

    class Row(val group: CallGroup, val name: String, val known: Boolean, val photo: Bitmap?, val sim: String?)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentRecentsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.filter.setOnCheckedStateChangeListener { _, _ -> reload() }
        b.more.setOnClickListener { v ->
            PopupMenu(requireContext(), v).apply {
                menu.add("Effacer tout le journal")
                setOnMenuItemClickListener { clearAll(); true }
            }.show()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest { load() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isHidden) main.missedSeen()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) main.missedSeen()
    }

    /** Filtre « Manqués » (notification d'appel manqué). */
    fun showMissed() {
        _b?.filter?.check(R.id.chipMissed)
    }

    override fun onBack(): Boolean {
        if (b.filter.checkedChipId == R.id.chipMissed) { b.filter.check(R.id.chipAll); return true }
        return false
    }

    private fun reload() {
        viewLifecycleOwner.lifecycleScope.launch { load() }
    }

    private suspend fun load() {
        val ctx = requireContext().applicationContext
        val missedOnly = b.filter.checkedChipId == R.id.chipMissed
        if (!DefaultApp.canReadLog(ctx)) {
            adapter.submit(emptyList())
            b.empty.text = "Téléphone n'a pas accès au journal d'appels."
            b.empty.visibility = View.VISIBLE
            return
        }
        val rows = withContext(Dispatchers.IO) {
            val calls = CallLogRepo.recent(ctx)
            val groups = if (missedOnly) Grouping.missed(calls) else Grouping.group(calls)
            val sims = simLabels()
            groups.map { g ->
                val n = g.number
                val c = if (g.last.hidden) null else app.contacts.get(n)
                Row(g, app.contacts.name(n, g.last.cachedName), c?.name != null, c?.photo, g.last.account?.let { sims[it] })
            }
        }
        _b ?: return
        adapter.submit(rows)
        b.empty.text = if (missedOnly) "Aucun appel manqué." else "Aucun appel pour l'instant."
        b.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Nom des SIM par identifiant de compte, seulement s'il y en a plusieurs. */
    @SuppressLint("MissingPermission")
    private fun simLabels(): Map<String, String> = runCatching {
        val tm = requireContext().getSystemService(TelecomManager::class.java)
        val accounts = tm.callCapablePhoneAccounts
        if (accounts.size < 2) emptyMap()
        else accounts.associate { it.id to (tm.getPhoneAccount(it)?.label?.toString() ?: "SIM") }
    }.getOrDefault(emptyMap())

    private fun options(row: Row) {
        val g = row.group
        val ctx = requireContext()
        val items = buildList {
            if (!g.last.hidden) { add("Envoyer un message"); add("Copier le numéro"); add("Bloquer ce numéro") }
            add("Supprimer du journal")
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(row.name)
            .setItems(items.toTypedArray()) { _, i ->
                when (items[i]) {
                    "Envoyer un message" -> if (!Dialer.sms(ctx, g.number)) main.snack("Aucune app de messages")
                    "Copier le numéro" -> {
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Numéro", Phone.display(g.number)))
                        main.snack("Numéro copié")
                    }
                    "Bloquer ce numéro" -> block(row)
                    "Supprimer du journal" -> {
                        val app = ctx.applicationContext
                        this.app.scope.launch { CallLogRepo.delete(app, g.calls.map { it.id }) }
                    }
                }
            }
            .show()
    }

    private fun block(row: Row) {
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Bloquer ${row.name} ?")
            .setMessage("Ses appels seront rejetés sans sonner.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Bloquer") { _, _ ->
                app.scope.launch {
                    Blocklist.block(ctx, row.group.number)
                    withContext(Dispatchers.Main) { if (_b != null) main.snack("Numéro bloqué") }
                }
            }
            .show()
    }

    private fun clearAll() {
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Effacer tout le journal ?")
            .setMessage("Tous les appels de la liste seront supprimés du téléphone.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Effacer") { _, _ -> app.scope.launch { CallLogRepo.clear(ctx) } }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var rows: List<Row> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Row>) { rows = list; notifyDataSetChanged() }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemCallBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val r = rows[position]
            val g = r.group
            val ctx = h.v.root.context
            val missed = g.last.type == fr.telephone.data.CallEntry.MISSED
            h.v.avatar.set(if (r.known) r.name else null, if (g.last.hidden) "hidden" else Phone.normalize(g.number), r.photo)
            h.v.name.text = if (g.count > 1) "${r.name} (${g.count})" else r.name
            h.v.name.setTextColor(ContextCompat.getColor(ctx, if (missed) R.color.hangup else CoreR.color.on_bg))
            h.v.type.setImageResource(CallUi.icon(g.last.type))
            h.v.type.setColorFilter(ContextCompat.getColor(ctx, if (missed) R.color.hangup else CoreR.color.muted))
            val parts = listOfNotNull(
                if (r.known) Phone.display(g.number) else null,
                Fmt.short(g.last.date),
                r.sim,
            )
            h.v.detail.text = parts.joinToString(" · ")
            h.v.root.contentDescription = "${r.name}, ${CallUi.label(g.last.type)}, ${Fmt.full(g.last.date)}"
            h.v.root.setOnClickListener {
                if (g.last.hidden) main.snack("Numéro masqué : impossible de rappeler") else main.call(g.number)
            }
            h.v.root.setOnLongClickListener { options(r); true }
            h.v.info.setOnClickListener {
                startActivity(CallDetailActivity.intent(ctx, g.calls.map { it.id }.toLongArray()))
            }
        }

        inner class H(val v: ItemCallBinding) : RecyclerView.ViewHolder(v.root)
    }
}
