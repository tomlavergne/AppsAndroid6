package fr.mail.data

import fr.mail.mime.Address
import fr.mail.mime.Part
import fr.mail.net.Servers

/** Façon de se connecter : mot de passe (ou mot de passe d'application), ou OAuth. */
enum class AuthKind { PASSWORD, GOOGLE, MICROSOFT }

data class Account(
    val id: Long,
    val email: String,
    val name: String,
    val servers: Servers,
    val auth: AuthKind,
    /** Mot de passe ou jeton de renouvellement, chiffré (Secrets). */
    val secret: String,
    val position: Int = 0,
) {
    val address get() = Address(name, email)
}

/** Rôle d'un dossier (attributs SPECIAL-USE, ou nom usuel). */
enum class Role(val label: String) {
    INBOX("Boîte de réception"), SENT("Envoyés"), DRAFTS("Brouillons"), ARCHIVE("Archives"),
    JUNK("Indésirables"), TRASH("Corbeille"), ALL("Tous les messages"), OTHER("");

    companion object {
        /** Ordre d'affichage. */
        val ORDER = listOf(INBOX, DRAFTS, SENT, ARCHIVE, ALL, JUNK, TRASH, OTHER)
    }
}

data class Folder(
    val id: Long,
    val accountId: Long,
    /** Nom sur le serveur (UTF-7 modifié). */
    val raw: String,
    /** Nom lisible, chemin complet (« Projets/2026 »). */
    val name: String,
    val role: Role,
    val delimiter: String?,
    val uidValidity: Long = 0,
    val uidNext: Long = 0,
    val syncedAt: Long = 0,
    val unread: Int = 0,
    /** Plus haut UID déjà notifié (nouveaux messages). */
    val notifiedUid: Long = 0,
) {
    /** Dernier élément du chemin. */
    val leaf: String get() = delimiter?.takeIf { it.isNotEmpty() }?.let { name.substringAfterLast(it) } ?: name

    val label: String get() = if (role != Role.OTHER) role.label else leaf

    /** Profondeur dans l'arborescence (0 = racine). */
    val depth: Int get() = delimiter?.takeIf { it.isNotEmpty() }?.let { d -> name.split(d).size - 1 } ?: 0
}

data class Msg(
    val id: Long,
    val accountId: Long,
    val folderId: Long,
    val uid: Long,
    val messageId: String,
    val inReplyTo: String?,
    val references: List<String>,
    val thread: Long,
    val subject: String,
    val from: Address?,
    val to: List<Address>,
    val cc: List<Address>,
    val replyTo: List<Address>,
    val date: Long,
    val seen: Boolean,
    val flagged: Boolean,
    val answered: Boolean,
    val size: Long,
    val preview: String,
    val hasAttachments: Boolean,
    val parts: List<Part>,
    val textPart: String?,
    val htmlPart: String?,
    val loaded: Boolean,
    val unsubscribe: String?,
) {
    val attachments: List<Part> get() = parts.filter { it.id != textPart && it.id != htmlPart && !(it.cid != null && !it.attachment && it.isImage && it.name == null) }
    val inline: List<Part> get() = parts.filter { it.cid != null && it.id != textPart && it.id != htmlPart }
}

/** Ligne de la liste : un fil (conversation) dans un ou plusieurs dossiers. */
data class ThreadRow(
    val thread: Long,
    val latestId: Long,
    val accountId: Long,
    val folderId: Long,
    val subject: String,
    val senders: String,
    val preview: String,
    val date: Long,
    val count: Int,
    val unread: Int,
    val flagged: Boolean,
    val hasAttachments: Boolean,
    val fromAddr: String,
)

/** Pièce jointe d'un brouillon : copie dans les fichiers de l'app. */
data class DraftFile(val name: String, val type: String, val path: String, val size: Long)

data class Draft(
    val id: Long = 0,
    val accountId: Long,
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    /** Message auquel on répond (pour le marquer « répondu »). */
    val replyMsg: Long = 0,
    val files: List<DraftFile> = emptyList(),
    /** Copie sur le serveur (dossier Brouillons). */
    val serverFolder: Long = 0,
    val serverUid: Long = 0,
    val updated: Long = 0,
    /** Copie sur le serveur à jour. */
    val uploaded: Boolean = false,
)

enum class OutState { QUEUED, SENDING, FAILED }

data class Outbox(
    val id: Long,
    val draftId: Long,
    val accountId: Long,
    val sendAt: Long,
    val state: OutState,
    val error: String?,
    val attempts: Int,
    val subject: String,
    val to: String,
)
