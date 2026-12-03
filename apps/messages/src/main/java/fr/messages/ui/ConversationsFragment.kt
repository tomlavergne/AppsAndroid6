package fr.messages.ui

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.messages.App
import fr.messages.MainActivity
import fr.messages.R
import fr.messages.data.Blocklist
import fr.messages.data.Conversation
import fr.messages.data.DefaultApp
import fr.messages.data.Phone
import fr.messages.data.Threads
import fr.messages.databinding.FragmentConversationsBinding
import fr.messages.notif.Notifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

/**
 * Liste des conversations, ou des conversations archivées (bouton d'archive de l'en-tête).
 * Recherche, glisser pour archiver, appui long pour sélectionner.
 */
class ConversationsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentConversationsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    /** Affiche les archives au lieu des conversations. */
    private val archivedMode = MutableStateFlow(false)
    private val archived get() = archivedMode.value

    private lateinit var adapter: ConversationAdapter
    private val query = MutableStateFlow("")
    private var selected = LinkedHashSet<Long>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentConversationsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        archivedMode.value = savedInstanceState?.getBoolean(STATE_ARCHIVED) ?: false
        b.fab.setOnClickListener { startActivity(ComposeActivity.newMessage(requireContext())) }
        b.archiveOpen.setOnClickListener { setArchivedMode(true) }
        b.archiveBack.setOnClickListener { setArchivedMode(false) }

        adapter = ConversationAdapter(::open, ::toggle)
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (!archived) if (dy > 8) b.fab.shrink() else if (dy < -8) b.fab.extend()
            }
        })
        ItemTouchHelper(swipe).attachToRecyclerView(b.list)
        b.search.doAfterTextChanged { query.value = it?.toString().orEmpty().trim() }

        b.selClose.setOnClickListener { clearSelection() }
        b.selPin.setOnClickListener { pinSelected() }
        b.selArchive.setOnClickListener { archiveSelected() }
        b.selRead.setOnClickListener { readSelected() }
        b.selBlock.setOnClickListener { blockSelected() }
        b.selDelete.setOnClickListener { deleteSelected() }
        applyMode()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.changes, app.store.meta, query, archivedMode) { _, _, q, _ -> q }.collectLatest { q ->
                    delay(if (q.isEmpty()) 100 else 250)
                    val rows = withContext(Dispatchers.IO) { runCatching { build(q) }.getOrDefault(emptyList()) }
                    show(rows, q)
                }
            }
        }
    }

    private fun setArchivedMode(on: Boolean) {
        if (on == archived) return
        selected.clear()
        updateSelection()
        if (on && query.value.isNotEmpty()) b.search.setText("")
        archivedMode.value = on
        applyMode()
        b.list.scrollToPosition(0)
    }

    private fun applyMode() {
        val b = _b ?: return
        b.title.text = if (archived) "Archivées" else "Messages"
        b.title.setPaddingRelative(if (archived) 0 else (20 * resources.displayMetrics.density).toInt(), 0, 0, 0)
        b.archiveBack.visibility = if (archived) View.VISIBLE else View.GONE
        b.archiveOpen.visibility = if (archived) View.GONE else View.VISIBLE
        b.search.visibility = if (archived) View.GONE else View.VISIBLE
        b.fab.visibility = if (archived) View.GONE else View.VISIBLE
        b.selArchive.setIconResource(if (archived) R.drawable.ic_unarchive else R.drawable.ic_archive)
        b.selArchive.contentDescription = if (archived) "Désarchiver" else "Archiver"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ARCHIVED, archived)
    }

    private fun show(rows: List<ConvRow>, q: String) {
        val b = _b ?: return
        adapter.rows = rows
        val present = rows.map { it.conv.id }.toSet()
        if (selected.retainAll(present)) updateSelection()
        b.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        b.empty.text = when {
            !DefaultApp.canReadSms(requireContext()) -> "Messages n'a pas accès aux SMS."
            q.isNotEmpty() -> "Aucun résultat pour « $q »"
            archived -> "Aucune conversation archivée.\n\nFais glisser une conversation pour l'archiver."
            else -> "Aucune conversation"
        }
    }

    private fun build(q: String): List<ConvRow> {
        val ctx = requireContext().applicationContext
        if (!DefaultApp.canReadSms(ctx)) return emptyList()
        val meta = app.store.meta.value
        val all = Threads.conversations(ctx).map {
            val m = meta[it.id]
            it.copy(pinned = m?.pinned == true, archived = m?.archived == true)
        }
        if (q.isEmpty()) {
            return all.filter { it.archived == archived }
                .sortedWith(compareByDescending<Conversation> { it.pinned }.thenByDescending { it.date })
                .map { row(it, it.snippet, it.date) }
        }
        // Recherche : conversations dont un participant correspond, puis messages contenant le texte.
        val nq = fold(q)
        val digits = q.filter { it.isDigit() }
        val byId = all.associateBy { it.id }
        val people = all.filter { c ->
            fold(app.contacts.title(c.addresses)).contains(nq) ||
                (digits.length >= 3 && c.addresses.any { a -> a.filter(Char::isDigit).contains(digits) || Phone.normalize(a).contains(digits) })
        }.map { row(it, it.snippet, it.date) }
        val hits = Threads.search(ctx, q).mapNotNull { h ->
            val c = byId[h.threadId] ?: return@mapNotNull null
            row(c, highlight(h.text, q), h.date, h.messageId, h.mms)
        }
        return people + hits
    }

    private fun row(c: Conversation, snippet: CharSequence, date: Long, highlight: Long = -1, mms: Boolean = false): ConvRow {
        val first = c.addresses.firstOrNull().orEmpty()
        val contact = if (c.isGroup) null else app.contacts.get(first)
        return ConvRow(c, app.contacts.title(c.addresses), snippet, date, contact?.name, contact?.photo, highlight, mms)
    }

    /** Extrait centré sur le texte trouvé, en gras. */
    private fun highlight(text: String, q: String): CharSequence {
        val i = fold(text).indexOf(fold(q))
        if (i < 0) return text
        val start = maxOf(0, i - 30)
        val excerpt = (if (start > 0) "…" else "") + text.substring(start)
        val at = i - start + (if (start > 0) 1 else 0)
        return SpannableString(excerpt).apply {
            setSpan(StyleSpan(Typeface.BOLD), at, minOf(excerpt.length, at + q.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun open(r: ConvRow) {
        if (selected.isNotEmpty()) { toggle(r); return }
        startActivity(ThreadActivity.intent(requireContext(), r.conv.id, r.highlight, r.highlightMms))
    }

    // ---------------------------------------------------------------- sélection

    private fun toggle(r: ConvRow) {
        if (r.highlight >= 0) { open(r); return }
        if (!selected.remove(r.conv.id)) selected.add(r.conv.id)
        updateSelection()
    }

    private fun clearSelection() {
        selected.clear()
        updateSelection()
    }

    private fun updateSelection() {
        val b = _b ?: return
        adapter.selected = selected.toSet()
        val on = selected.isNotEmpty()
        b.selectionBar.visibility = if (on) View.VISIBLE else View.GONE
        b.titleBar.visibility = if (on) View.INVISIBLE else View.VISIBLE
        b.selCount.text = selected.size.toString()
        val convs = selectedConvs()
        b.selPin.visibility = if (archived) View.GONE else View.VISIBLE
        b.selPin.contentDescription = if (convs.isNotEmpty() && convs.all { it.pinned }) "Détacher" else "Épingler"
        b.selRead.visibility = if (convs.any { !it.read }) View.VISIBLE else View.GONE
    }

    private fun selectedConvs() = adapter.rows.map { it.conv }.filter { it.id in selected }.distinctBy { it.id }

    private fun pinSelected() {
        val ids = selected.toList()
        val pin = !selectedConvs().all { it.pinned }
        app.scope.launch { app.store.setPinned(ids, pin) }
        clearSelection()
    }

    private fun archiveSelected() {
        val ids = selected.toList()
        val wasArchived = archived
        app.scope.launch { app.store.setArchived(ids, !wasArchived) }
        val n = ids.size
        main.snack(
            if (wasArchived) (if (n == 1) "Conversation désarchivée" else "$n conversations désarchivées")
            else (if (n == 1) "Conversation archivée" else "$n conversations archivées"),
            "Annuler",
        ) { app.scope.launch { app.store.setArchived(ids, wasArchived) } }
        clearSelection()
    }

    private fun readSelected() {
        val ids = selected.toList()
        val ctx = requireContext().applicationContext
        app.scope.launch { ids.forEach { Threads.markRead(ctx, it); Notifier.cancel(ctx, it) } }
        clearSelection()
    }

    private fun blockSelected() {
        val numbers = selectedConvs().flatMap { it.addresses }.distinct()
        if (numbers.isEmpty()) return
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (numbers.size == 1) "Bloquer ${app.contacts.name(numbers[0])} ?" else "Bloquer ${numbers.size} numéros ?")
            .setMessage("Leurs SMS et MMS ne seront plus reçus. Sous Android 7 et plus, la liste est celle du téléphone : les appels sont bloqués aussi.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Bloquer") { _, _ ->
                val ids = selected.toList()
                app.scope.launch { numbers.forEach { Blocklist.block(ctx, it) }; app.store.setArchived(ids, true) }
                main.snack(if (numbers.size == 1) "Numéro bloqué" else "Numéros bloqués")
                clearSelection()
            }
            .show()
    }

    private fun deleteSelected() {
        val ids = selected.toList()
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (ids.size == 1) "Supprimer la conversation ?" else "Supprimer ${ids.size} conversations ?")
            .setMessage("Tous leurs messages seront effacés du téléphone.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                app.scope.launch { Threads.deleteThreads(ctx, ids); app.store.forget(ids); ids.forEach { Notifier.cancel(ctx, it) } }
                clearSelection()
            }
            .show()
    }

    override fun onBack(): Boolean {
        if (selected.isNotEmpty()) { clearSelection(); return true }
        if (query.value.isNotEmpty()) { b.search.setText(""); return true }
        if (archived) { setArchivedMode(false); return true }
        return false
    }

    /** Glisser une conversation l'archive (ou la désarchive dans les archives). */
    private val swipe = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
        override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
            if (selected.isNotEmpty() || query.value.isNotEmpty()) 0 else super.getSwipeDirs(rv, vh)

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
            val r = adapter.rows.getOrNull(vh.bindingAdapterPosition) ?: return
            val id = r.conv.id
            adapter.rows = adapter.rows - r
            val wasArchived = archived
            app.scope.launch { app.store.setArchived(listOf(id), !wasArchived) }
            main.snack(if (wasArchived) "Conversation désarchivée" else "Conversation archivée", "Annuler") {
                app.scope.launch { app.store.setArchived(listOf(id), wasArchived) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private companion object {
        const val STATE_ARCHIVED = "archived"
    }
}
