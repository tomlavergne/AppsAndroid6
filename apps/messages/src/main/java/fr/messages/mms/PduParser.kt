package fr.messages.mms

/**
 * Décodeur binaire des MMS (OMA-MMS-ENC, codage WSP) : avis de MMS (m-notification-ind),
 * message téléchargé (m-retrieve-conf), réponse d'envoi (m-send-conf). Tolérant : un en-tête
 * inconnu est sauté, une partie illisible est ignorée. Kotlin pur.
 */
object PduParser {
    private val WELL_KNOWN_TYPES = arrayOf(
        "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar",
        "text/x-vCard", "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event", "multipart/*",
        "multipart/mixed", "multipart/form-data", "multipart/byterantes", "multipart/alternative", "application/*",
        "application/java-vm", "application/x-www-form-urlencoded", "application/x-hdmlc", "application/vnd.wap.wmlc",
        "application/vnd.wap.wmlscriptc", "application/vnd.wap.wta-eventc", "application/vnd.wap.uaprof",
        "application/vnd.wap.wtls-ca-certificate", "application/vnd.wap.wtls-user-certificate",
        "application/x-x509-ca-cert", "application/x-x509-user-cert", "image/*", "image/gif", "image/jpeg",
        "image/tiff", "image/png", "image/vnd.wap.wbmp", "application/vnd.wap.multipart.*",
        "application/vnd.wap.multipart.mixed", "application/vnd.wap.multipart.form-data",
        "application/vnd.wap.multipart.byteranges", "application/vnd.wap.multipart.alternative", "application/xml",
        "text/xml", "application/vnd.wap.wbxml", "application/x-x968-cross-cert", "application/x-x968-ca-cert",
        "application/x-x968-user-cert", "text/vnd.wap.si", "application/vnd.wap.sic", "text/vnd.wap.sl",
        "application/vnd.wap.slc", "text/vnd.wap.co", "application/vnd.wap.coc", "application/vnd.wap.multipart.related",
        "application/vnd.wap.sia", "text/vnd.wap.connectivity-xml", "application/vnd.wap.connectivity-wbxml",
        "application/pkcs7-mime", "application/vnd.wap.hashed-certificate", "application/vnd.wap.signed-certificate",
        "application/vnd.wap.cert-response", "application/xhtml+xml", "application/wml+xml", "text/css",
        "application/vnd.wap.mms-message",
    )

    private fun wellKnown(i: Int) = WELL_KNOWN_TYPES.getOrElse(i) { "application/octet-stream" }

    class ContentType(val mime: String) {
        var charset = 0
        var name: String? = null
        var start: String? = null
        var type: String? = null
    }

    fun parse(bytes: ByteArray): Pdu {
        val r = Reader(bytes)
        var type = 0
        var tid: String? = null
        var version = Pdu.VERSION_1_2
        var from: String? = null
        val to = ArrayList<String>()
        val cc = ArrayList<String>()
        var subject: String? = null
        var date = 0L
        var location: String? = null
        var size = 0L
        var expiry = 0L
        var messageId: String? = null
        var responseStatus = 0
        var status = 0
        var deliveryReport = false
        var ct: ContentType? = null
        while (r.has()) {
            val f = r.peek()
            if (f < 0x80) { // en-tête d'application en texte : nom puis valeur
                r.textBytes(); if (r.has()) r.textBytes()
                continue
            }
            r.u8()
            when (f and 0x7F) {
                0x0C -> type = r.u8()
                0x18 -> tid = r.text()
                0x0D -> version = r.integer().toInt()
                0x09 -> {
                    val len = r.valueLength()
                    val stop = r.pos + len
                    from = if (len > 0 && r.u8() == 0x80 && r.pos < stop) clean(r.encodedString()) else null
                    r.pos = stop
                }
                0x17 -> to += clean(r.encodedString())
                0x02 -> cc += clean(r.encodedString())
                0x16 -> subject = r.encodedString()
                0x05 -> date = r.longInt()
                0x03 -> location = r.text()
                0x0E -> size = r.longInt()
                0x08 -> {
                    val len = r.valueLength()
                    val stop = r.pos + len
                    r.u8()
                    expiry = r.integer()
                    r.pos = stop
                }
                0x0B -> messageId = r.text()
                0x12 -> responseStatus = r.u8()
                0x15 -> status = r.u8()
                0x06 -> deliveryReport = r.u8() == 0x80
                0x04 -> { ct = contentType(r); break }
                else -> r.skipValue()
            }
        }
        val parts = when {
            ct == null || !r.has() -> emptyList()
            isMultipart(ct.mime) -> multipart(r)
            else -> listOf(PduPart(ct.mime, r.rest(), ct.name, charset = ct.charset))
        }
        return Pdu(
            type, tid, version, from, to, cc, subject, date, location, size, expiry, messageId,
            responseStatus, status, deliveryReport, ct?.mime, parts,
        )
    }

    private fun isMultipart(mime: String) =
        mime.startsWith("application/vnd.wap.multipart", ignoreCase = true) || mime.startsWith("multipart/", ignoreCase = true)

    /** Retire le suffixe de type d'adresse : « +336…/TYPE=PLMN » → « +336… ». */
    fun clean(address: String) = address.substringBefore("/TYPE=").trim()

    fun contentType(r: Reader): ContentType {
        val x = r.peek()
        if (x >= 0x80) { r.u8(); return ContentType(wellKnown(x and 0x7F)) }
        if (x >= 32 || x == 0) return ContentType(r.text())
        val len = r.valueLength()
        val stop = r.pos + len
        val m = r.peek()
        val ct = ContentType(
            when {
                m >= 0x80 -> wellKnown(r.u8() and 0x7F)
                m < 31 -> wellKnown(r.longInt().toInt())
                else -> r.text()
            }
        )
        while (r.pos < stop) {
            val p = r.peek()
            if (p >= 0x80) {
                r.u8()
                when (p and 0x7F) {
                    0x01 -> ct.charset = if (r.peek() in 32..127) { r.text(); 0 } else r.integer().toInt()
                    0x05, 0x17 -> ct.name = r.text()
                    0x06, 0x18 -> if (ct.name == null) ct.name = r.text() else r.text()
                    0x09 -> ct.type = if (r.peek() >= 0x80) wellKnown(r.u8() and 0x7F) else r.text()
                    0x0A, 0x19 -> ct.start = r.text()
                    else -> r.skipValue()
                }
            } else {
                r.textBytes()
                if (r.pos < stop) r.skipValue()
            }
        }
        r.pos = stop
        return ct
    }

    private fun multipart(r: Reader): List<PduPart> {
        val n = r.uintvar().toInt()
        val parts = ArrayList<PduPart>()
        repeat(n) {
            if (!r.has()) return parts
            val headersLen = r.uintvar().toInt()
            val dataLen = r.uintvar().toInt()
            val hEnd = r.pos + headersLen
            val ct = contentType(r)
            var cid: String? = null
            var cl: String? = null
            while (r.pos < hEnd) {
                val h = r.peek()
                if (h >= 0x80) {
                    r.u8()
                    when (h and 0x7F) {
                        0x0E -> cl = r.text()
                        0x40 -> cid = r.text()
                        else -> r.skipValue()
                    }
                } else {
                    val name = String(r.textBytes(), Charsets.UTF8)
                    val value = if (r.pos < hEnd) String(r.textBytes(), Charsets.UTF8) else ""
                    when {
                        name.equals("Content-ID", true) -> cid = value
                        name.equals("Content-Location", true) -> cl = value
                    }
                }
            }
            r.pos = hEnd
            val end = minOf(r.pos + dataLen, r.size)
            val data = r.bytes.copyOfRange(r.pos, end)
            r.pos = end
            if (isMultipart(ct.mime)) {
                parts += runCatching { multipart(Reader(data)) }.getOrDefault(emptyList())
            } else {
                parts += PduPart(ct.mime, data, ct.name ?: cl, cid?.trim('<', '>', '"'), cl ?: ct.name, ct.charset)
            }
        }
        return parts
    }

    class Reader(val bytes: ByteArray) {
        var pos = 0
        val size get() = bytes.size

        fun has() = pos < bytes.size
        fun peek() = bytes[pos].toInt() and 0xFF
        fun u8() = bytes[pos++].toInt() and 0xFF
        fun rest(): ByteArray = bytes.copyOfRange(pos, bytes.size).also { pos = bytes.size }

        fun uintvar(): Long {
            var r = 0L
            while (true) {
                val x = u8()
                r = (r shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) return r
            }
        }

        fun valueLength(): Int {
            val x = u8()
            return when {
                x < 31 -> x
                x == 31 -> uintvar().toInt()
                else -> { pos--; 0 }
            }
        }

        fun longInt(): Long {
            val n = u8()
            var r = 0L
            repeat(n) { r = (r shl 8) or u8().toLong() }
            return r
        }

        /** Entier court (un octet ≥ 0x80) ou long. */
        fun integer(): Long = if (peek() >= 0x80) (u8() and 0x7F).toLong() else longInt()

        /** Chaîne terminée par 0, guillemet ou 0x7F d'échappement retirés. */
        fun textBytes(): ByteArray {
            if (has() && (peek() == 0x7F || peek() == 0x22)) pos++
            val start = pos
            while (pos < bytes.size && bytes[pos].toInt() != 0) pos++
            val r = bytes.copyOfRange(start, pos)
            if (pos < bytes.size) pos++
            return r
        }

        fun text(): String = String(textBytes(), Charsets.UTF8)

        /** Chaîne avec jeu de caractères éventuel (sujet, adresses). */
        fun encodedString(): String {
            if (peek() > 31) return Charsets.decode(textBytes(), Charsets.MIB_UTF8)
            val len = valueLength()
            val stop = pos + len
            val cs = if (peek() in 32..127) { textBytes(); Charsets.MIB_UTF8 } else integer().toInt()
            val s = Charsets.decode(textBytes(), cs)
            pos = stop
            return s
        }

        /** Saute une valeur d'en-tête inconnue selon la règle générale WSP. */
        fun skipValue() {
            val x = peek()
            when {
                x < 31 -> pos += 1 + x
                x == 31 -> { pos++; pos += uintvar().toInt() }
                x < 128 -> textBytes()
                else -> pos++
            }
        }
    }
}
