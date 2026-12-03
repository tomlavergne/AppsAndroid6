package fr.messages.mms

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import fr.messages.data.Threads

/** Écriture d'un MMS dans le provider Telephony : message, parties, adresses. */
object MmsStore {
    const val ADDR_FROM = 137
    const val ADDR_TO = 151
    const val ADDR_CC = 130
    private const val INSERT_ADDRESS_TOKEN = "insert-address-token"

    /**
     * Enregistre [pdu] dans la boîte [box] (Mms.MESSAGE_BOX_*). Pour un message envoyé,
     * l'expéditeur est « moi » ; [dateMs] est l'heure affichée.
     */
    fun insert(
        ctx: Context, pdu: Pdu, box: Int, threadId: Long, subId: Int, read: Boolean, dateMs: Long,
        contentLocation: String? = pdu.contentLocation,
    ): Uri? {
        val cr = ctx.contentResolver
        val textOnly = pdu.parts.all { it.isText || it.isSmil }
        val v = ContentValues().apply {
            put(Mms.THREAD_ID, threadId)
            put(Mms.DATE, dateMs / 1000)
            put(Mms.DATE_SENT, if (pdu.date > 0) pdu.date else dateMs / 1000)
            put(Mms.MESSAGE_BOX, box)
            put(Mms.READ, if (read) 1 else 0)
            put(Mms.SEEN, if (read) 1 else 0)
            put(Mms.MESSAGE_TYPE, pdu.type)
            put(Mms.MMS_VERSION, pdu.version)
            put(Mms.MESSAGE_CLASS, "personal")
            put(Mms.CONTENT_TYPE, pdu.contentType ?: Pdu.MULTIPART_RELATED)
            put(Mms.PRIORITY, 129)
            put(Mms.READ_REPORT, 129)
            put(Mms.DELIVERY_REPORT, if (pdu.deliveryReport) 128 else 129)
            put(Mms.SUBSCRIPTION_ID, subId)
            put(Mms.TEXT_ONLY, if (textOnly) 1 else 0)
            put(Mms.MESSAGE_SIZE, if (pdu.messageSize > 0) pdu.messageSize else pdu.parts.sumOf { it.data.size.toLong() })
            pdu.transactionId?.let { put(Mms.TRANSACTION_ID, it) }
            pdu.messageId?.let { put(Mms.MESSAGE_ID, it) }
            contentLocation?.let { put(Mms.CONTENT_LOCATION, it) }
            if (pdu.expiry > 0) put(Mms.EXPIRY, pdu.expiry)
            pdu.subject?.let {
                // Le système stocke le sujet comme octets UTF-8 lus en ISO-8859-1.
                put(Mms.SUBJECT, String(it.toByteArray(Charsets.UTF8), kotlin.text.Charsets.ISO_8859_1)); put(Mms.SUBJECT_CHARSET, 106)
            }
        }
        val uri = cr.insert(Mms.CONTENT_URI, v) ?: return null
        val id = uri.lastPathSegment ?: return null
        val partsUri = Uri.parse("content://mms/$id/part")
        pdu.parts.forEachIndexed { i, p ->
            val pv = ContentValues().apply {
                put(Mms.Part.MSG_ID, id)
                put(Mms.Part.SEQ, if (p.isSmil) -1 else i)
                put(Mms.Part.CONTENT_TYPE, p.contentType)
                p.name?.let { put(Mms.Part.NAME, it); put(Mms.Part.FILENAME, it) }
                p.contentId?.let { put(Mms.Part.CONTENT_ID, "<$it>") }
                p.contentLocation?.let { put(Mms.Part.CONTENT_LOCATION, it) }
                if (p.isText || p.isSmil) {
                    put(Mms.Part.CHARSET, Charsets.MIB_UTF8)
                    put(Mms.Part.TEXT, p.text)
                } else if (p.charset != 0) {
                    put(Mms.Part.CHARSET, p.charset)
                }
            }
            val partUri = cr.insert(partsUri, pv) ?: return@forEachIndexed
            if (!p.isText && !p.isSmil) runCatching { cr.openOutputStream(partUri)?.use { it.write(p.data) } }
        }
        val addrUri = Uri.parse("content://mms/$id/addr")
        fun addr(a: String, type: Int) = cr.insert(addrUri, ContentValues().apply {
            put(Mms.Addr.ADDRESS, a); put(Mms.Addr.TYPE, type); put(Mms.Addr.CHARSET, 106); put(Mms.Addr.MSG_ID, id)
        })
        if (box == Mms.MESSAGE_BOX_INBOX) addr(pdu.from ?: "", ADDR_FROM) else addr(INSERT_ADDRESS_TOKEN, ADDR_FROM)
        pdu.to.forEach { addr(it, ADDR_TO) }
        pdu.cc.forEach { addr(it, ADDR_CC) }
        return uri
    }

    /** Parties d'un MMS enregistré, relues pour un renvoi. */
    fun readParts(ctx: Context, mmsId: Long): List<PduPart> {
        val parts = Threads.parts(ctx, listOf(mmsId))[mmsId].orEmpty()
        return parts.mapNotNull { p ->
            val data = if (p.isText || p.isSmil) (p.text ?: "").toByteArray(Charsets.UTF8)
            else runCatching { ctx.contentResolver.openInputStream(Threads.partUri(p.id))?.use { it.readBytes() } }.getOrNull() ?: return@mapNotNull null
            val name = p.name ?: "part${p.id}"
            PduPart(p.type, data, name, name.substringBeforeLast('.'), name, if (p.isText || p.isSmil) Charsets.MIB_UTF8 else 0)
        }
    }

    fun setBox(ctx: Context, uri: Uri, box: Int, messageId: String? = null) {
        ctx.contentResolver.update(uri, ContentValues().apply {
            put(Mms.MESSAGE_BOX, box); messageId?.let { put(Mms.MESSAGE_ID, it) }
        }, null, null)
    }
}
