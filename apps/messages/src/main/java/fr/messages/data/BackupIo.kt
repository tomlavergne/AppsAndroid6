package fr.messages.data

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.util.JsonReader
import android.util.JsonToken
import fr.messages.App
import fr.messages.mms.MmsStore
import fr.messages.mms.Pdu
import fr.messages.mms.PduPart
import fr.messages.schedule.Scheduler
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer

/**
 * Export et import de la sauvegarde, message par message (les pièces jointes ne sont jamais
 * toutes en mémoire). L'import ajoute ce qui manque, sans doublons ni rien effacer.
 */
object BackupIo {
    class Summary(val sms: Int, val mms: Int)

    fun export(ctx: Context, out: OutputStream): Summary {
        val app = App.instance
        val w = out.bufferedWriter()
        var nSms = 0
        var nMms = 0
        val keys = HashMap<Long, String>()
        Threads.conversations(ctx).forEach { keys[it.id] = Phone.key(it.addresses) }
        w.write("{\"format\":\"${Backup.FORMAT}\",\"version\":${Backup.VERSION},\"savedAt\":${System.currentTimeMillis()}")
        w.write(",\"prefs\":" + JSONObject(app.prefs.export()).toString())
        w.write(",\"meta\":" + JSONArray().apply {
            app.store.exportMeta { keys[it] }.forEach { (k, m) -> put(Backup.metaToJson(Backup.Meta(k, m.archived, m.pinned))) }
        }.toString())
        w.write(",\"scheduled\":" + JSONArray().apply { app.store.scheduled.value.forEach { put(Backup.scheduledToJson(it)) } }.toString())
        w.write(",\"sms\":[")
        ctx.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT, Sms.TYPE, Sms.READ, Sms.STATUS, Sms.SUBSCRIPTION_ID),
            null, null, "date",
        )?.use { c ->
            while (c.moveToNext()) {
                val s = Backup.Sms(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3), c.getInt(4), c.getInt(5) != 0, c.getInt(6), c.getInt(7))
                record(w, nSms++, Backup.smsToJson(s))
            }
        }
        w.write("],\"mms\":[")
        ctx.contentResolver.query(
            Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.MESSAGE_BOX, Mms.DATE, Mms.DATE_SENT, Mms.READ, Mms.MESSAGE_TYPE, Mms.SUBJECT, Mms.MESSAGE_ID, Mms.SUBSCRIPTION_ID),
            "${Mms.MESSAGE_TYPE}!=${Threads.MMS_NOTIFICATION}", null, "date",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val parts = Threads.parts(ctx, listOf(id))[id].orEmpty().map { p ->
                    val bytes = if (p.isText || p.isSmil) null
                    else runCatching { ctx.contentResolver.openInputStream(Threads.partUri(p.id))?.use { it.readBytes() } }.getOrNull()
                    Backup.MmsPart(p.type, p.name, null, p.text, bytes)
                }
                val m = Backup.Mms(
                    c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4) != 0, c.getInt(5), c.getString(6), c.getString(7), c.getInt(8),
                    Threads.mmsAddresses(ctx, id), parts,
                )
                record(w, nMms++, Backup.mmsToJson(m))
            }
        }
        w.write("]}")
        w.flush()
        return Summary(nSms, nMms)
    }

    private fun record(w: Writer, index: Int, o: JSONObject) {
        if (index > 0) w.write(",")
        w.write("\n")
        w.write(o.toString())
    }

    /** Ajoute le contenu de la sauvegarde ; renvoie le nombre de messages ajoutés. */
    fun import(ctx: Context, input: InputStream): Summary {
        val r = JsonReader(input.bufferedReader())
        var nSms = 0
        var nMms = 0
        var formatOk = false
        val meta = ArrayList<Backup.Meta>()
        val own = Sims.ownNumbers(ctx)
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "format" -> formatOk = r.nextString() == Backup.FORMAT
                "prefs" -> App.instance.prefs.import((readValue(r) as? JSONObject)?.let { o -> o.keys().asSequence().associateWith { o.get(it) } }.orEmpty())
                "meta" -> (readValue(r) as? JSONArray)?.let { a -> (0 until a.length()).forEach { meta += Backup.metaFromJson(a.getJSONObject(it)) } }
                "scheduled" -> (readValue(r) as? JSONArray)?.let { a ->
                    (0 until a.length()).map { Backup.scheduledFromJson(a.getJSONObject(it)) }.filter { it.at > System.currentTimeMillis() }.forEach {
                        val id = App.instance.store.saveScheduled(it)
                        Scheduler.enqueue(ctx, it.copy(id = id))
                    }
                }
                "sms" -> {
                    require(formatOk) { "Ce fichier n'est pas une sauvegarde de Messages." }
                    r.beginArray()
                    while (r.hasNext()) if (insertSms(ctx, Backup.smsFromJson(readValue(r) as JSONObject))) nSms++
                    r.endArray()
                }
                "mms" -> {
                    require(formatOk) { "Ce fichier n'est pas une sauvegarde de Messages." }
                    r.beginArray()
                    while (r.hasNext()) if (insertMms(ctx, Backup.mmsFromJson(readValue(r) as JSONObject), own)) nMms++
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        require(formatOk) { "Ce fichier n'est pas une sauvegarde de Messages." }
        if (meta.isNotEmpty()) {
            App.instance.store.importMeta(meta.map { ThreadMeta(Threads.threadId(ctx, it.key.split(';')), it.archived, it.pinned) })
        }
        return Summary(nSms, nMms)
    }

    private fun insertSms(ctx: Context, s: Backup.Sms): Boolean {
        val cr = ctx.contentResolver
        val exists = cr.query(Sms.CONTENT_URI, arrayOf(Sms._ID), "address=? AND date=? AND type=?", arrayOf(s.address, s.date.toString(), s.type.toString()), null)
            ?.use { it.count > 0 } ?: false
        if (exists || s.address.isBlank()) return false
        cr.insert(Sms.CONTENT_URI, ContentValues().apply {
            put(Sms.ADDRESS, s.address); put(Sms.BODY, s.body); put(Sms.DATE, s.date); put(Sms.DATE_SENT, s.dateSent)
            put(Sms.TYPE, s.type); put(Sms.READ, if (s.read) 1 else 0); put(Sms.SEEN, 1); put(Sms.STATUS, s.status)
            put(Sms.SUBSCRIPTION_ID, s.subId); put(Sms.THREAD_ID, Threads.threadId(ctx, listOf(s.address)))
        }) ?: return false
        return true
    }

    private fun insertMms(ctx: Context, m: Backup.Mms, own: List<String>): Boolean {
        val exists = ctx.contentResolver.query(Mms.CONTENT_URI, arrayOf(Mms._ID), "date=? AND msg_box=?", arrayOf(m.date.toString(), m.box.toString()), null)
            ?.use { it.count > 0 } ?: false
        if (exists) return false
        val from = m.addresses.firstOrNull { it.second == MmsStore.ADDR_FROM }?.first
        val to = m.addresses.filter { it.second == MmsStore.ADDR_TO }.map { it.first }
        val cc = m.addresses.filter { it.second == MmsStore.ADDR_CC }.map { it.first }
        val participants = if (m.box == Mms.MESSAGE_BOX_INBOX) {
            var others = (to + cc).filter { a -> own.none { Phone.same(it, a) } }
            if (own.isEmpty() && to.size == 1 && cc.isEmpty()) others = emptyList()
            listOfNotNull(from) + others
        } else {
            to + cc
        }.filter { it.isNotBlank() && it != "insert-address-token" }.distinctBy { Phone.normalize(it) }
        if (participants.isEmpty()) return false
        val parts = m.parts.map { p ->
            val data = p.data ?: (p.text ?: "").toByteArray()
            val text = p.type.startsWith("text/plain") || p.type == Pdu.SMIL
            PduPart(p.type, data, p.name, p.cid ?: p.name?.substringBeforeLast('.'), p.name, if (text) 106 else 0)
        }
        val pdu = Pdu(
            type = m.messageType, from = if (m.box == Mms.MESSAGE_BOX_INBOX) from else null, to = to, cc = cc, subject = m.subject,
            date = m.dateSent, messageId = m.messageId, contentType = Pdu.MULTIPART_RELATED, parts = parts,
        )
        return MmsStore.insert(ctx, pdu, m.box, Threads.threadId(ctx, participants), m.subId, m.read, m.date * 1000, null) != null
    }

    /** Valeur JSON quelconque lue en flux, convertie en org.json. */
    private fun readValue(r: JsonReader): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { o ->
            r.beginObject(); while (r.hasNext()) o.put(r.nextName(), readValue(r) ?: JSONObject.NULL); r.endObject()
        }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { a ->
            r.beginArray(); while (r.hasNext()) a.put(readValue(r) ?: JSONObject.NULL); r.endArray()
        }
        JsonToken.STRING -> r.nextString()
        JsonToken.NUMBER -> r.nextString().let { s -> s.toLongOrNull() ?: s.toDouble() }
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> { r.nextNull(); null }
        else -> { r.skipValue(); null }
    }
}
