package fr.mail.data

/** Rôle d'un dossier d'après ses attributs (RFC 6154), sinon d'après son nom usuel. Kotlin pur. */
object Roles {
    private val NAMES = mapOf(
        Role.SENT to setOf("sent", "sent items", "sent messages", "sent mail", "envoyés", "envoyes", "messages envoyés", "éléments envoyés", "elements envoyes", "outbox.sent", "inbox.sent"),
        Role.DRAFTS to setOf("drafts", "draft", "brouillons", "brouillon", "inbox.drafts"),
        Role.TRASH to setOf("trash", "deleted", "deleted items", "deleted messages", "corbeille", "éléments supprimés", "elements supprimes", "bin", "inbox.trash"),
        Role.JUNK to setOf("junk", "spam", "junk e-mail", "junk email", "courrier indésirable", "courrier indesirable", "indésirables", "pourriel", "inbox.junk", "inbox.spam"),
        Role.ARCHIVE to setOf("archive", "archives", "inbox.archive"),
    )

    /** [flags] en minuscules (« \\sent »). Un seul dossier par rôle : voir [assign]. */
    fun of(name: String, flags: Set<String>, delimiter: String?): Role {
        if (name.equals("INBOX", true)) return Role.INBOX
        when {
            "\\sent" in flags -> return Role.SENT
            "\\drafts" in flags -> return Role.DRAFTS
            "\\trash" in flags -> return Role.TRASH
            "\\junk" in flags -> return Role.JUNK
            "\\archive" in flags -> return Role.ARCHIVE
            "\\all" in flags -> return Role.ALL
        }
        val leaf = (delimiter?.takeIf { it.isNotEmpty() }?.let { name.substringAfterLast(it) } ?: name).lowercase().trim()
        val full = name.lowercase().trim()
        for ((role, names) in NAMES) if (leaf in names || full in names) return role
        return Role.OTHER
    }

    /**
     * Rôles d'une liste de dossiers : attributs du serveur d'abord ; un rôle déjà pris par un attribut
     * n'est pas redonné à un dossier d'après son nom (un vieux « Sent » à côté de « Éléments envoyés »).
     */
    fun assign(list: List<Triple<String, Set<String>, String?>>): List<Role> {
        val byFlag = list.map { (name, flags, d) -> if (flags.any { it in FLAGS } || name.equals("INBOX", true)) of(name, flags, d) else null }
        val taken = byFlag.filterNotNull().filter { it != Role.OTHER }.toMutableSet()
        return list.mapIndexed { i, (name, flags, d) ->
            byFlag[i] ?: of(name, flags, d).let { r -> if (r == Role.OTHER || r in taken) Role.OTHER else { taken += r; r } }
        }
    }

    private val FLAGS = setOf("\\sent", "\\drafts", "\\trash", "\\junk", "\\archive", "\\all")
}
