package fr.messages.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Format de la sauvegarde JSON : un enregistrement par SMS ou MMS (pièces jointes en base64),
 * l'état des conversations repéré par leurs destinataires, les envois programmés et les réglages.
 * Conversions pures, testées sur JVM ; la lecture et l'écriture en flux sont dans [BackupIo].
 */
@OptIn(ExperimentalEncodingApi::class)
object Backup {
    const val FORMAT = "messages-backup"
    const val VERSION = 1

    data class Sms(
        val address: String, val body: String, val date: Long, val dateSent: Long, val type: Int,
        val read: Boolean, val status: Int, val subId: Int,
    )

    class MmsPart(val type: String, val name: String?, val cid: String?, val text: String?, val data: ByteArray?)

    class Mms(
        val box: Int, val date: Long, val dateSent: Long, val read: Boolean, val messageType: Int,
        val subject: String?, val messageId: String?, val subId: Int,
        /** Adresse et type (137 = de, 151 = à, 130 = cc). */
        val addresses: List<Pair<String, Int>>,
        val parts: List<MmsPart>,
    )

    data class Meta(val key: String, val archived: Boolean, val pinned: Boolean)

    fun smsToJson(s: Sms): JSONObject = JSONObject()
        .put("address", s.address).put("body", s.body).put("date", s.date).put("dateSent", s.dateSent)
        .put("type", s.type).put("read", s.read).put("status", s.status).put("subId", s.subId)

    fun smsFromJson(o: JSONObject) = Sms(
        o.getString("address"), o.optString("body"), o.getLong("date"), o.optLong("dateSent"), o.optInt("type", 1),
        o.optBoolean("read", true), o.optInt("status", -1), o.optInt("subId", -1),
    )

    fun mmsToJson(m: Mms): JSONObject = JSONObject()
        .put("box", m.box).put("date", m.date).put("dateSent", m.dateSent).put("read", m.read).put("mType", m.messageType)
        .put("subject", m.subject ?: JSONObject.NULL).put("messageId", m.messageId ?: JSONObject.NULL).put("subId", m.subId)
        .put("addresses", JSONArray().apply { m.addresses.forEach { put(JSONObject().put("address", it.first).put("type", it.second)) } })
        .put("parts", JSONArray().apply {
            m.parts.forEach { p ->
                put(
                    JSONObject().put("type", p.type).put("name", p.name ?: JSONObject.NULL).put("cid", p.cid ?: JSONObject.NULL)
                        .put("text", p.text ?: JSONObject.NULL).put("data", p.data?.let { Base64.encode(it) } ?: JSONObject.NULL)
                )
            }
        })

    fun mmsFromJson(o: JSONObject): Mms {
        val addrs = o.optJSONArray("addresses") ?: JSONArray()
        val parts = o.optJSONArray("parts") ?: JSONArray()
        return Mms(
            box = o.optInt("box", 1), date = o.getLong("date"), dateSent = o.optLong("dateSent"), read = o.optBoolean("read", true),
            messageType = o.optInt("mType", 132), subject = o.str("subject"), messageId = o.str("messageId"), subId = o.optInt("subId", -1),
            addresses = (0 until addrs.length()).map { addrs.getJSONObject(it) }.map { it.getString("address") to it.getInt("type") },
            parts = (0 until parts.length()).map { parts.getJSONObject(it) }.map {
                MmsPart(it.getString("type"), it.str("name"), it.str("cid"), it.str("text"), it.str("data")?.let { d -> Base64.decode(d) })
            },
        )
    }

    fun metaToJson(m: Meta): JSONObject = JSONObject().put("key", m.key).put("archived", m.archived).put("pinned", m.pinned)
    fun metaFromJson(o: JSONObject) = Meta(o.getString("key"), o.optBoolean("archived"), o.optBoolean("pinned"))

    /** Envoi programmé, sans ses pièces jointes (fichiers propres au téléphone). */
    fun scheduledToJson(s: Scheduled): JSONObject = JSONObject()
        .put("addresses", JSONArray(s.addresses)).put("body", s.body).put("subId", s.subId).put("at", s.at)

    fun scheduledFromJson(o: JSONObject): Scheduled {
        val a = o.optJSONArray("addresses") ?: JSONArray()
        return Scheduled(0, (0 until a.length()).map { a.getString(it) }, o.optString("body"), emptyList(), o.optInt("subId", -1), o.getLong("at"))
    }

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k)
}
