package fr.messages.data

/** Conversation du téléphone (table des fils du provider Telephony), plus l'état propre à l'app. */
data class Conversation(
    val id: Long,
    val addresses: List<String>,
    val snippet: String,
    /** En ms. */
    val date: Long,
    val read: Boolean,
    val count: Int,
    val error: Boolean = false,
    val pinned: Boolean = false,
    val archived: Boolean = false,
) {
    val isGroup get() = addresses.size > 1
}

/** Archivage et épingle d'une conversation (base de l'app). */
data class ThreadMeta(val threadId: Long, val archived: Boolean, val pinned: Boolean)

enum class Status { NONE, SENDING, SENT, DELIVERED, NOT_DELIVERED, FAILED }

/** SMS ou MMS d'une conversation. */
data class Message(
    val id: Long,
    val mms: Boolean,
    val threadId: Long,
    /** Expéditeur pour un message reçu, destinataire pour un SMS envoyé. */
    val address: String,
    val body: String,
    /** En ms. */
    val date: Long,
    val incoming: Boolean,
    val status: Status,
    val read: Boolean,
    val subId: Int,
    val parts: List<Part> = emptyList(),
    val subject: String? = null,
    /** MMS annoncé mais pas encore téléchargé. */
    val notDownloaded: Boolean = false,
    val size: Long = 0,
) {
    /** Texte court pour une notification ou un aperçu. */
    fun preview(): String {
        if (body.isNotBlank()) return body
        if (notDownloaded) return "MMS à télécharger"
        val media = parts.firstOrNull { !it.isText && !it.isSmil }
        return when {
            media == null -> subject ?: ""
            media.type.startsWith("image/") -> "Photo"
            media.type.startsWith("video/") -> "Vidéo"
            media.type.startsWith("audio/") -> "Audio"
            else -> "Pièce jointe"
        }
    }
}

/** Partie d'un MMS stockée par le provider (content://mms/part/<id>). */
data class Part(val id: Long, val type: String, val name: String?, val text: String?) {
    val isText get() = type.startsWith("text/plain", ignoreCase = true)
    val isSmil get() = type.equals("application/smil", ignoreCase = true)
}

/** Résultat de recherche : un message qui contient le texte cherché. */
data class SearchHit(val threadId: Long, val messageId: Long, val mms: Boolean, val text: String, val date: Long)

/** Pièce jointe copiée dans le stockage de l'app (envoi programmé). */
data class StoredFile(val path: String, val mime: String, val name: String)

data class Scheduled(
    val id: Long,
    val addresses: List<String>,
    val body: String,
    val files: List<StoredFile>,
    /** SIM choisie, -1 = SIM par défaut. */
    val subId: Int,
    /** Heure d'envoi en ms. */
    val at: Long,
    val failed: Boolean = false,
)

data class Sim(val subId: Int, val slot: Int, val label: String, val number: String) {
    val short get() = "SIM ${slot + 1}"
}
