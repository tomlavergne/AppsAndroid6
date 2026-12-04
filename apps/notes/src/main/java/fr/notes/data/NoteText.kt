package fr.notes.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Une note. Une liste à cocher est gardée en texte, une ligne par élément (« [ ] lait », « [x] pain ») :
 * elle reste lisible à l'export, au partage et dans la recherche.
 * [trashedAt] = 0 : pas dans la corbeille.
 */
data class Note(
    val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val checklist: Boolean = false,
    val color: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashedAt: Long = 0,
    val created: Long = 0,
    val updated: Long = 0,
) {
    /** Rien d'écrit : une telle note n'est pas gardée. */
    val isEmpty: Boolean
        get() = title.isBlank() && (if (checklist) NoteText.items(body).all { it.text.isBlank() } else body.isBlank())
}

/** Texte des notes, en Kotlin pur (testé). */
object NoteText {
    data class Item(val text: String, val checked: Boolean)

    private const val OPEN = "[ ] "
    private const val DONE = "[x] "
    const val DAY = 24 * 3600 * 1000L
    const val TRASH_DAYS = 30

    // --- Listes à cocher ---

    /** Éléments d'une liste ; une ligne sans case devient un élément à cocher, une ligne vide est ignorée. */
    fun items(body: String): List<Item> = body.lines().mapNotNull { line ->
        when {
            line.startsWith("[x] ", true) -> Item(line.substring(4), true)
            line.startsWith(OPEN) -> Item(line.substring(4), false)
            line.equals("[x]", true) -> Item("", true)
            line == "[ ]" -> Item("", false)
            line.isBlank() -> null
            else -> Item(line.trim(), false)
        }
    }

    fun body(items: List<Item>): String =
        items.joinToString("\n") { (if (it.checked) DONE else OPEN) + it.text.replace('\n', ' ') }

    /** Texte → liste : une ligne par élément. */
    fun toChecklist(text: String): String = body(items(text))

    /** Liste → texte : les cases disparaissent. */
    fun toText(body: String): String = items(body).joinToString("\n") { it.text }

    /** Les éléments cochés passent en bas, dans leur ordre. */
    fun sorted(items: List<Item>): List<Item> = items.filter { !it.checked } + items.filter { it.checked }

    fun toggle(items: List<Item>, index: Int): List<Item> =
        sorted(items.mapIndexed { i, it -> if (i == index) it.copy(checked = !it.checked) else it })

    // --- Affichage ---

    /** Une ligne cochée ou non, pour l'aperçu et le partage. */
    private fun line(it: Item) = (if (it.checked) "☑ " else "☐ ") + it.text

    /** Aperçu dans la liste des notes : [max] lignes au plus. */
    fun preview(n: Note, max: Int = 8): String {
        if (n.checklist) {
            val items = items(n.body).filter { it.text.isNotBlank() }
            val shown = items.take(max).joinToString("\n") { line(it) }
            return if (items.size > max) "$shown\n+ ${items.size - max}" else shown
        }
        return n.body.trim().lines().take(max).joinToString("\n")
    }

    /** Titre, ou à défaut la première ligne du texte. */
    fun label(n: Note): String = n.title.trim().ifEmpty {
        val first = if (n.checklist) items(n.body).firstOrNull { it.text.isNotBlank() }?.text.orEmpty()
        else n.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        first.trim().take(80)
    }

    /** Texte envoyé par « Partager » et l'export en texte. */
    fun share(n: Note): String {
        val body = if (n.checklist) items(n.body).joinToString("\n") { line(it) } else n.body.trim()
        return listOf(n.title.trim(), body).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    // --- Recherche ---

    /** Minuscules sans accents : « Été » et « ete » se trouvent. */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    fun matches(n: Note, query: String): Boolean {
        val q = fold(query.trim())
        return q.isEmpty() || fold(n.title + "\n" + n.body).contains(q)
    }

    private val linkRegex = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"']+""")

    /** Liens du texte (sans la ponctuation finale). */
    fun links(text: String): List<String> = linkRegex.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']') }
        .map { if (it.startsWith("www.", true)) "https://$it" else it }
        .distinct().toList()

    // --- Corbeille ---

    fun expired(n: Note, now: Long): Boolean = n.trashedAt > 0 && now - n.trashedAt >= TRASH_DAYS * DAY

    /** Jours restants avant la suppression définitive (au moins 1 tant que la note est là). */
    fun daysLeft(n: Note, now: Long): Int {
        val left = n.trashedAt + TRASH_DAYS * DAY - now
        return ((left + DAY - 1) / DAY).toInt().coerceAtLeast(1)
    }

    // --- Export et import ---

    fun toJson(notes: List<Note>): String {
        val arr = JSONArray()
        notes.forEach { n ->
            arr.put(JSONObject().apply {
                put("title", n.title); put("body", n.body); put("checklist", n.checklist)
                put("color", n.color); put("pinned", n.pinned); put("archived", n.archived)
                put("created", n.created); put("updated", n.updated)
            })
        }
        return JSONObject().put("app", "fr.notes").put("version", 1).put("notes", arr).toString(2)
    }

    /** Notes d'une sauvegarde ; une erreur si le fichier n'en est pas une. */
    fun fromJson(s: String): List<Note> {
        val t = s.trim()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).getJSONArray("notes")
        val now = System.currentTimeMillis()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val created = o.optLong("created", now)
            Note(
                title = o.optString("title"), body = o.optString("body"),
                checklist = o.optBoolean("checklist"), color = o.optString("color"),
                pinned = o.optBoolean("pinned"), archived = o.optBoolean("archived"),
                created = created, updated = o.optLong("updated", created),
            )
        }.filter { !it.isEmpty }
    }

    /** Notes importées qui ne sont pas déjà là (même date de création et même contenu). */
    fun fresh(existing: List<Note>, imported: List<Note>): List<Note> {
        val keys = existing.map { Triple(it.created, it.title, it.body) }.toHashSet()
        return imported.filter { keys.add(Triple(it.created, it.title, it.body)) }
    }

    fun toText(notes: List<Note>): String = notes.joinToString("\n\n————\n\n") { share(it) } + "\n"
}
