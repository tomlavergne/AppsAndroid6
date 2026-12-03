package fr.messages.mms

import java.nio.charset.Charset

/**
 * Message MMS sous forme décodée (OMA-MMS-ENC 1.2). Seuls les en-têtes utiles à l'app sont gardés.
 * Kotlin pur, testé sur JVM.
 */
class Pdu(
    val type: Int,
    val transactionId: String? = null,
    val version: Int = VERSION_1_2,
    /** Expéditeur, sans le suffixe « /TYPE=PLMN » ; null = « à compléter par le réseau ». */
    val from: String? = null,
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val subject: String? = null,
    /** En secondes. */
    val date: Long = 0,
    val contentLocation: String? = null,
    val messageSize: Long = 0,
    /** Expiration en secondes (relative ou absolue, telle que reçue). */
    val expiry: Long = 0,
    val messageId: String? = null,
    val responseStatus: Int = 0,
    val status: Int = 0,
    val deliveryReport: Boolean = false,
    val contentType: String? = null,
    val parts: List<PduPart> = emptyList(),
) {
    companion object {
        const val SEND_REQ = 0x80
        const val SEND_CONF = 0x81
        const val NOTIFICATION_IND = 0x82
        const val NOTIFYRESP_IND = 0x83
        const val RETRIEVE_CONF = 0x84
        const val ACKNOWLEDGE_IND = 0x85
        const val DELIVERY_IND = 0x86

        const val VERSION_1_2 = 0x12
        const val STATUS_RETRIEVED = 0x81
        const val RESPONSE_OK = 0x80

        const val MULTIPART_RELATED = "application/vnd.wap.multipart.related"
        const val MULTIPART_MIXED = "application/vnd.wap.multipart.mixed"
        const val SMIL = "application/smil"
    }
}

class PduPart(
    val contentType: String,
    val data: ByteArray,
    val name: String? = null,
    val contentId: String? = null,
    val contentLocation: String? = null,
    /** Jeu de caractères MIBenum (106 = UTF-8), 0 si absent. */
    val charset: Int = 0,
) {
    val isText get() = contentType.startsWith("text/plain", ignoreCase = true)
    val isSmil get() = contentType.equals(Pdu.SMIL, ignoreCase = true)
    val text: String get() = Charsets.decode(data, charset)

    companion object {
        fun text(s: String, name: String = "text.txt") =
            PduPart("text/plain", s.toByteArray(Charsets.UTF8), name, name, name, Charsets.MIB_UTF8)
    }
}

/** Jeux de caractères des MMS (numéros MIBenum de l'IANA). */
object Charsets {
    const val MIB_UTF8 = 106
    val UTF8: Charset = kotlin.text.Charsets.UTF_8

    fun forMib(mib: Int): Charset = when (mib) {
        3 -> kotlin.text.Charsets.US_ASCII
        4 -> kotlin.text.Charsets.ISO_8859_1
        1000, 1013 -> kotlin.text.Charsets.UTF_16BE
        1014 -> kotlin.text.Charsets.UTF_16LE
        1015 -> kotlin.text.Charsets.UTF_16
        else -> UTF8
    }

    fun decode(bytes: ByteArray, mib: Int): String = String(bytes, forMib(mib))
}
