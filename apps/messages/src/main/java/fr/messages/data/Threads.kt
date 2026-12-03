package fr.messages.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms

/**
 * Lecture et écriture des SMS/MMS dans le provider Telephony, partagé avec le reste du système.
 * Seule l'app SMS par défaut peut y écrire. Méthodes bloquantes : à appeler hors du fil principal.
 */
object Threads {
    private val CONVERSATIONS: Uri = Uri.parse("content://mms-sms/conversations?simple=true")
    private val CANONICAL: Uri = Uri.parse("content://mms-sms/canonical-addresses")
    private val PARTS: Uri = Uri.parse("content://mms/part")
    /** Racine à observer pour suivre tous les changements. */
    val ROOT: Uri = Uri.parse("content://mms-sms/")

    /** Type de MMS « avis de message à télécharger ». */
    const val MMS_NOTIFICATION = 130

    // ---------------------------------------------------------------- conversations

    private fun canonical(ctx: Context): Map<Long, String> {
        val map = HashMap<Long, String>()
        ctx.contentResolver.query(CANONICAL, arrayOf("_id", "address"), null, null, null)?.use {
            while (it.moveToNext()) map[it.getLong(0)] = it.getString(1).orEmpty()
        }
        return map
    }

    /** Toutes les conversations non vides, la plus récente en premier (sans l'état de l'app). */
    fun conversations(ctx: Context, selection: String? = null, args: Array<String>? = null): List<Conversation> {
        val canon = canonical(ctx)
        val list = ArrayList<Conversation>()
        ctx.contentResolver.query(
            CONVERSATIONS, arrayOf("_id", "date", "message_count", "recipient_ids", "snippet", "read", "error"),
            selection, args, "date DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val ids = c.getString(3).orEmpty().split(' ').mapNotNull { it.toLongOrNull() }
                list += Conversation(
                    id = c.getLong(0), addresses = ids.mapNotNull { canon[it] }, snippet = c.getString(4).orEmpty(),
                    date = c.getLong(1), read = c.getInt(5) != 0, count = c.getInt(2), error = c.getInt(6) != 0,
                )
            }
        }
        return list.filter { selection != null || it.count > 0 }
            .map { if (it.snippet.isBlank() && it.count > 0) it.copy(snippet = lastMmsPreview(ctx, it.id)) else it }
    }

    fun conversation(ctx: Context, threadId: Long): Conversation? =
        conversations(ctx, "_id=?", arrayOf(threadId.toString())).firstOrNull()

    fun addressesOf(ctx: Context, threadId: Long): List<String> = conversation(ctx, threadId)?.addresses.orEmpty()

    fun threadId(ctx: Context, addresses: Collection<String>): Long =
        Telephony.Threads.getOrCreateThreadId(ctx, addresses.toSet())

    /** Un MMS sans sujet laisse l'aperçu de la conversation vide : on prend son texte. */
    private fun lastMmsPreview(ctx: Context, threadId: Long): String {
        val id = ctx.contentResolver.query(Mms.CONTENT_URI, arrayOf(Mms._ID), "thread_id=?", arrayOf(threadId.toString()), "date DESC")
            ?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return ""
        val parts = parts(ctx, listOf(id))[id].orEmpty()
        return Message(id, true, threadId, "", parts.textOf(), 0, true, Status.NONE, true, -1, parts).preview()
    }

    // ---------------------------------------------------------------- messages

    /** Les [limit] derniers SMS et MMS d'une conversation, du plus ancien au plus récent. */
    fun messages(ctx: Context, threadId: Long, limit: Int, group: Boolean, fallbackAddress: String): List<Message> {
        val cr = ctx.contentResolver
        val out = ArrayList<Message>()
        cr.query(
            Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE, Sms.READ, Sms.STATUS, Sms.SUBSCRIPTION_ID),
            "thread_id=?", arrayOf(threadId.toString()), "date DESC LIMIT $limit",
        )?.use { c -> while (c.moveToNext()) out += c.sms(threadId) }
        val mms = ArrayList<Message>()
        cr.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID, Mms.DATE, Mms.MESSAGE_BOX, Mms.READ, Mms.SUBJECT, Mms.SUBJECT_CHARSET, Mms.MESSAGE_TYPE, Mms.SUBSCRIPTION_ID, Mms.MESSAGE_SIZE, Mms.STATUS),
            "thread_id=?", arrayOf(threadId.toString()), "date DESC LIMIT $limit",
        )?.use { c ->
            while (c.moveToNext()) {
                val box = c.getInt(2)
                mms += Message(
                    id = c.getLong(0), mms = true, threadId = threadId, address = fallbackAddress, body = "",
                    date = c.getLong(1) * 1000, incoming = box == Mms.MESSAGE_BOX_INBOX,
                    status = when (box) {
                        Mms.MESSAGE_BOX_OUTBOX -> Status.SENDING
                        Mms.MESSAGE_BOX_FAILED -> Status.FAILED
                        Mms.MESSAGE_BOX_SENT -> Status.SENT
                        else -> Status.NONE
                    },
                    read = c.getInt(3) != 0, subId = c.getInt(7), subject = subject(c.getString(4), c.getInt(5)),
                    notDownloaded = c.getInt(6) == MMS_NOTIFICATION, size = c.getLong(8),
                )
            }
        }
        if (mms.isNotEmpty()) {
            val parts = parts(ctx, mms.map { it.id })
            mms.forEach { m ->
                val p = parts[m.id].orEmpty()
                val from = if (group && m.incoming) sender(ctx, m.id) ?: m.address else m.address
                out += m.copy(parts = p, body = p.textOf(), address = from)
            }
        }
        return out.sortedBy { it.date }.takeLast(limit)
    }

    private fun Cursor.sms(threadId: Long): Message {
        val type = getInt(4)
        val st = getInt(6)
        return Message(
            id = getLong(0), mms = false, threadId = threadId, address = getString(1).orEmpty(), body = getString(2).orEmpty(),
            date = getLong(3), incoming = type == Sms.MESSAGE_TYPE_INBOX,
            status = when (type) {
                Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED -> Status.SENDING
                Sms.MESSAGE_TYPE_FAILED -> Status.FAILED
                Sms.MESSAGE_TYPE_SENT -> when {
                    st == Sms.STATUS_COMPLETE -> Status.DELIVERED
                    st >= Sms.STATUS_FAILED -> Status.NOT_DELIVERED
                    else -> Status.SENT
                }
                else -> Status.NONE
            },
            read = getInt(5) != 0, subId = getInt(7),
        )
    }

    private fun List<Part>.textOf() = filter { it.isText }.mapNotNull { it.text }.joinToString("\n")

    /** Sujet tel que stocké par le système (octets ISO-8859-1 d'une chaîne UTF-8). */
    private fun subject(raw: String?, charset: Int): String? {
        if (raw.isNullOrBlank()) return null
        return if (charset == 106) runCatching { String(raw.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) }.getOrDefault(raw) else raw
    }

    /** Parties des MMS donnés, par id de message. */
    fun parts(ctx: Context, ids: List<Long>): Map<Long, List<Part>> {
        if (ids.isEmpty()) return emptyMap()
        val map = HashMap<Long, MutableList<Part>>()
        ids.chunked(200).forEach { chunk ->
            ctx.contentResolver.query(
                PARTS, arrayOf(Mms.Part._ID, Mms.Part.MSG_ID, Mms.Part.CONTENT_TYPE, Mms.Part.NAME, Mms.Part.CONTENT_LOCATION, Mms.Part.TEXT),
                "mid IN (${chunk.joinToString(",")})", null, "_id",
            )?.use { c ->
                while (c.moveToNext()) {
                    map.getOrPut(c.getLong(1)) { ArrayList() } +=
                        Part(c.getLong(0), c.getString(2).orEmpty(), c.getString(3) ?: c.getString(4), c.getString(5))
                }
            }
        }
        return map
    }

    fun partUri(id: Long): Uri = Uri.parse("content://mms/part/$id")

    /** Expéditeur d'un MMS reçu (adresse de type « from »). */
    fun sender(ctx: Context, mmsId: Long): String? =
        ctx.contentResolver.query(Uri.parse("content://mms/$mmsId/addr"), arrayOf(Mms.Addr.ADDRESS), "type=137", null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Adresses d'un MMS par type (137 = de, 151 = à, 130 = cc). */
    fun mmsAddresses(ctx: Context, mmsId: Long): List<Pair<String, Int>> =
        ctx.contentResolver.query(Uri.parse("content://mms/$mmsId/addr"), arrayOf(Mms.Addr.ADDRESS, Mms.Addr.TYPE), null, null, null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0).orEmpty() to c.getInt(1)) } }.orEmpty()

    /** Messages reçus non lus, pour la notification. */
    fun unread(ctx: Context, threadId: Long, group: Boolean, address: String): List<Message> =
        messages(ctx, threadId, 12, group, address).filter { it.incoming && !it.read }

    /** SIM du dernier message de la conversation, -1 si inconnue. */
    fun lastSubId(ctx: Context, threadId: Long): Int =
        ctx.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.SUBSCRIPTION_ID), "thread_id=?", arrayOf(threadId.toString()), "date DESC LIMIT 1")
            ?.use { if (it.moveToFirst()) it.getInt(0) else -1 } ?: -1

    // ---------------------------------------------------------------- recherche

    fun search(ctx: Context, query: String, limit: Int = 100): List<SearchHit> {
        val like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val hits = ArrayList<SearchHit>()
        val cr = ctx.contentResolver
        cr.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.THREAD_ID, Sms.BODY, Sms.DATE), "body LIKE ? ESCAPE '\\'", arrayOf(like), "date DESC LIMIT $limit")
            ?.use { c -> while (c.moveToNext()) hits += SearchHit(c.getLong(1), c.getLong(0), false, c.getString(2).orEmpty(), c.getLong(3)) }
        val texts = HashMap<Long, String>()
        cr.query(PARTS, arrayOf(Mms.Part.MSG_ID, Mms.Part.TEXT), "ct='text/plain' AND text LIKE ? ESCAPE '\\'", arrayOf(like), null)
            ?.use { c -> while (c.moveToNext() && texts.size < limit) texts[c.getLong(0)] = c.getString(1).orEmpty() }
        if (texts.isNotEmpty()) {
            cr.query(Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.THREAD_ID, Mms.DATE), "_id IN (${texts.keys.joinToString(",")})", null, null)
                ?.use { c -> while (c.moveToNext()) hits += SearchHit(c.getLong(1), c.getLong(0), true, texts[c.getLong(0)].orEmpty(), c.getLong(2) * 1000) }
        }
        return hits.sortedByDescending { it.date }.take(limit)
    }

    // ---------------------------------------------------------------- écritures

    fun insertIncomingSms(ctx: Context, address: String, body: String, dateSent: Long, subId: Int): Uri? {
        val v = ContentValues().apply {
            put(Sms.ADDRESS, address); put(Sms.BODY, body); put(Sms.DATE, System.currentTimeMillis()); put(Sms.DATE_SENT, dateSent)
            put(Sms.READ, 0); put(Sms.SEEN, 0); put(Sms.TYPE, Sms.MESSAGE_TYPE_INBOX); put(Sms.SUBSCRIPTION_ID, subId)
            put(Sms.THREAD_ID, threadId(ctx, listOf(address)))
        }
        return ctx.contentResolver.insert(Sms.Inbox.CONTENT_URI, v)
    }

    fun insertOutgoingSms(ctx: Context, address: String, body: String, threadId: Long, subId: Int, report: Boolean): Uri? {
        val v = ContentValues().apply {
            put(Sms.ADDRESS, address); put(Sms.BODY, body); put(Sms.DATE, System.currentTimeMillis()); put(Sms.DATE_SENT, System.currentTimeMillis())
            put(Sms.READ, 1); put(Sms.SEEN, 1); put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX); put(Sms.SUBSCRIPTION_ID, subId)
            put(Sms.STATUS, if (report) Sms.STATUS_PENDING else Sms.STATUS_NONE); put(Sms.THREAD_ID, threadId)
        }
        return ctx.contentResolver.insert(Sms.CONTENT_URI, v)
    }

    /** Change le type d'un SMS (envoyé, échec…) ; « envoyé » n'écrase pas un échec déjà noté. */
    fun setSmsType(ctx: Context, uri: Uri, type: Int, errorCode: Int = 0) {
        val v = ContentValues().apply { put(Sms.TYPE, type); if (errorCode != 0) put(Sms.ERROR_CODE, errorCode) }
        val where = if (type == Sms.MESSAGE_TYPE_SENT) "type != ${Sms.MESSAGE_TYPE_FAILED}" else null
        ctx.contentResolver.update(uri, v, where, null)
    }

    fun setSmsStatus(ctx: Context, uri: Uri, status: Int) {
        ctx.contentResolver.update(uri, ContentValues().apply { put(Sms.STATUS, status) }, null, null)
    }

    fun threadOfSms(ctx: Context, uri: Uri): Long =
        ctx.contentResolver.query(uri, arrayOf(Sms.THREAD_ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else -1 } ?: -1

    fun threadOfMms(ctx: Context, uri: Uri): Long =
        ctx.contentResolver.query(uri, arrayOf(Mms.THREAD_ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else -1 } ?: -1

    fun markRead(ctx: Context, threadId: Long) {
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        val args = arrayOf(threadId.toString())
        ctx.contentResolver.update(Sms.CONTENT_URI, v, "thread_id=? AND (read=0 OR seen=0)", args)
        ctx.contentResolver.update(Mms.CONTENT_URI, v, "thread_id=? AND (read=0 OR seen=0)", args)
    }

    fun deleteThreads(ctx: Context, ids: Collection<Long>) {
        ids.forEach { ctx.contentResolver.delete(ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, it), null, null) }
    }

    fun deleteMessage(ctx: Context, m: Message) {
        ctx.contentResolver.delete(ContentUris.withAppendedId(if (m.mms) Mms.CONTENT_URI else Sms.CONTENT_URI, m.id), null, null)
    }

    fun smsUri(id: Long): Uri = ContentUris.withAppendedId(Sms.CONTENT_URI, id)
    fun mmsUri(id: Long): Uri = ContentUris.withAppendedId(Mms.CONTENT_URI, id)
}
