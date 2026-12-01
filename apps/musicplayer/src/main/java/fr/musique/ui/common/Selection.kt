package fr.musique.ui.common

import fr.musique.data.Track

/** Écran capable de sélection multiple ; la barre d'actions de MainActivity agit sur lui. */
interface SelectionHost {
    fun selectedTracks(): List<Track>
    fun selectionCount(): Int
    fun selectAll()
    fun clearSelection()
}

/**
 * Sélection multiple d'une liste de titres. Les lignes sont identifiées par leur id (position + chemin),
 * ce qui permet de sélectionner deux fois le même titre dans une playlist.
 */
class TrackSelection(
    private val adapter: RowsAdapter,
    /** Prévient la barre d'actions (ouverture, compteur, fermeture). */
    private val onChange: (TrackSelection) -> Unit,
) : SelectionHost {
    private val ids = LinkedHashSet<String>()
    val active get() = ids.isNotEmpty()

    fun toggle(row: Row.TrackRow) {
        if (!ids.remove(row.id)) ids += row.id
        publish()
    }

    /** Après un rafraîchissement de la liste : oublie les lignes disparues. */
    fun prune() {
        val present = adapter.currentList.filterIsInstance<Row.TrackRow>().map { it.id }.toHashSet()
        if (ids.retainAll(present)) publish() else adapter.setSelection(ids)
    }

    private fun publish() {
        adapter.setSelection(ids)
        onChange(this)
    }

    override fun selectedTracks(): List<Track> =
        adapter.currentList.filterIsInstance<Row.TrackRow>().filter { it.id in ids }.map { it.track }

    override fun selectionCount() = ids.size

    override fun selectAll() {
        adapter.currentList.filterIsInstance<Row.TrackRow>().forEach { ids += it.id }
        publish()
    }

    override fun clearSelection() {
        if (ids.isEmpty()) return
        ids.clear()
        publish()
    }
}
