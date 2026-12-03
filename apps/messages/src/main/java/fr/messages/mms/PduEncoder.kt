package fr.messages.mms

import java.io.ByteArrayOutputStream

/**
 * Encodeur binaire des MMS (OMA-MMS-ENC 1.2, codage WSP). Produit les m-send-req envoyés par
 * l'app et les m-notifyresp-ind qui accusent un téléchargement ; sait aussi écrire les autres
 * types pour les tests. Kotlin pur.
 */
object PduEncoder {
    // En-têtes MMS (valeur | 0x80)
    private const val H_CC = 0x82
    private const val H_CONTENT_LOCATION = 0x83
    private const val H_CONTENT_TYPE = 0x84
    private const val H_DATE = 0x85
    private const val H_DELIVERY_REPORT = 0x86
    private const val H_EXPIRY = 0x88
    private const val H_FROM = 0x89
    private const val H_MESSAGE_CLASS = 0x8A
    private const val H_MESSAGE_ID = 0x8B
    private const val H_MESSAGE_TYPE = 0x8C
    private const val H_VERSION = 0x8D
    private const val H_MESSAGE_SIZE = 0x8E
    private const val H_READ_REPORT = 0x90
    private const val H_RESPONSE_STATUS = 0x92
    private const val H_STATUS = 0x95
    private const val H_SUBJECT = 0x96
    private const val H_TO = 0x97
    private const val H_TRANSACTION_ID = 0x98

    // Paramètres de Content-Type (WSP)
    private const val P_CHARSET = 0x81
    private const val P_NAME = 0x85
    private const val P_TYPE = 0x89
    private const val P_START = 0x8A

    // En-têtes des parties
    private const val PH_CONTENT_LOCATION = 0x8E
    private const val PH_CONTENT_ID = 0xC0

    private const val YES = 0x80
    private const val NO = 0x81
    private const val CLASS_PERSONAL = 0x80
    private const val INSERT_ADDRESS = 0x81
    private const val ADDRESS_PRESENT = 0x80
    private const val EXPIRY_RELATIVE = 0x81
    private const val WELL_KNOWN_MULTIPART_RELATED = 0x33

    /** Requête d'envoi : destinataires (numéros ou e-mails), pièces dont la SMIL en premier. */
    fun sendReq(
        to: List<String>,
        parts: List<PduPart>,
        transactionId: String,
        dateSeconds: Long,
        subject: String? = null,
        deliveryReport: Boolean = false,
    ): ByteArray = encode(
        Pdu(
            type = Pdu.SEND_REQ, transactionId = transactionId, to = to, subject = subject, date = dateSeconds,
            deliveryReport = deliveryReport, contentType = Pdu.MULTIPART_RELATED, parts = parts,
        )
    )

    /** Accusé de téléchargement envoyé au centre MMS une fois le message récupéré. */
    fun notifyRespInd(transactionId: String): ByteArray = encode(
        Pdu(type = Pdu.NOTIFYRESP_IND, transactionId = transactionId, status = Pdu.STATUS_RETRIEVED)
    )

    fun encode(p: Pdu): ByteArray {
        val o = Out()
        // Type, identifiant de transaction et version doivent venir en premier, dans cet ordre.
        o.byte(H_MESSAGE_TYPE); o.byte(p.type)
        p.transactionId?.let { o.byte(H_TRANSACTION_ID); o.text(it) }
        o.byte(H_VERSION); o.byte(p.version or 0x80)
        if (p.date > 0) { o.byte(H_DATE); o.longInt(p.date) }
        if (p.type == Pdu.SEND_REQ || p.type == Pdu.RETRIEVE_CONF || p.type == Pdu.NOTIFICATION_IND) {
            o.byte(H_FROM)
            if (p.from == null) {
                o.valueLength(1); o.byte(INSERT_ADDRESS)
            } else {
                val v = Out().apply { byte(ADDRESS_PRESENT); encodedString(address(p.from)) }.bytes()
                o.valueLength(v.size); o.bytes(v)
            }
        }
        p.to.forEach { o.byte(H_TO); o.encodedString(address(it)) }
        p.cc.forEach { o.byte(H_CC); o.encodedString(address(it)) }
        p.subject?.takeIf { it.isNotEmpty() }?.let { o.byte(H_SUBJECT); o.encodedString(it) }
        if (p.type == Pdu.SEND_REQ || p.type == Pdu.NOTIFICATION_IND || p.type == Pdu.RETRIEVE_CONF) {
            o.byte(H_MESSAGE_CLASS); o.byte(CLASS_PERSONAL)
        }
        if (p.type == Pdu.NOTIFICATION_IND) {
            o.byte(H_MESSAGE_SIZE); o.longInt(p.messageSize)
            o.byte(H_EXPIRY)
            val v = Out().apply { byte(EXPIRY_RELATIVE); longInt(p.expiry) }.bytes()
            o.valueLength(v.size); o.bytes(v)
        }
        if (p.type == Pdu.SEND_REQ) {
            o.byte(H_DELIVERY_REPORT); o.byte(if (p.deliveryReport) YES else NO)
            o.byte(H_READ_REPORT); o.byte(NO)
        }
        p.messageId?.let { o.byte(H_MESSAGE_ID); o.text(it) }
        p.contentLocation?.let { o.byte(H_CONTENT_LOCATION); o.text(it) }
        if (p.type == Pdu.SEND_CONF) { o.byte(H_RESPONSE_STATUS); o.byte(p.responseStatus) }
        if (p.type == Pdu.NOTIFYRESP_IND) { o.byte(H_STATUS); o.byte(p.status) }
        if (p.contentType != null && p.parts.isNotEmpty()) {
            o.byte(H_CONTENT_TYPE)
            val smil = p.parts.firstOrNull { it.isSmil }
            val ct = Out().apply {
                if (p.contentType == Pdu.MULTIPART_RELATED) byte(WELL_KNOWN_MULTIPART_RELATED or 0x80) else text(p.contentType)
                if (smil != null) {
                    byte(P_START); text("<" + (smil.contentId ?: "smil") + ">")
                    byte(P_TYPE); text(Pdu.SMIL)
                }
            }.bytes()
            o.valueLength(ct.size); o.bytes(ct)
            multipart(o, p.parts)
        }
        return o.bytes()
    }

    private fun multipart(o: Out, parts: List<PduPart>) {
        o.uintvar(parts.size.toLong())
        for (part in parts) {
            val ct = Out().apply {
                text(part.contentType)
                if (part.charset != 0) { byte(P_CHARSET); integer(part.charset.toLong()) }
                part.name?.let { byte(P_NAME); text(it) }
            }.bytes()
            val headers = Out().apply {
                valueLength(ct.size); bytes(ct)
                part.contentLocation?.let { byte(PH_CONTENT_LOCATION); text(it) }
                part.contentId?.let { byte(PH_CONTENT_ID); quoted("<$it>") }
            }.bytes()
            o.uintvar(headers.size.toLong())
            o.uintvar(part.data.size.toLong())
            o.bytes(headers)
            o.bytes(part.data)
        }
    }

    /** Numéro de téléphone → « +336…/TYPE=PLMN » ; e-mail tel quel. */
    fun address(a: String): String = when {
        '@' in a || "/TYPE=" in a -> a
        else -> a.filter { it.isDigit() || it == '+' } + "/TYPE=PLMN"
    }

    /** Présentation SMIL minimale : une diapositive par média, puis le texte. */
    fun smil(parts: List<PduPart>): PduPart {
        val body = StringBuilder()
        for (p in parts) {
            val src = p.contentLocation ?: p.name ?: continue
            val tag = when {
                p.isText -> "text"
                p.contentType.startsWith("image/") -> "img"
                p.contentType.startsWith("video/") -> "video"
                p.contentType.startsWith("audio/") -> "audio"
                else -> "ref"
            }
            val region = if (p.isText) "Text" else "Image"
            body.append("<par dur=\"5000ms\"><$tag src=\"$src\" region=\"$region\"/></par>")
        }
        val xml = "<smil><head><layout><root-layout/>" +
            "<region id=\"Image\" fit=\"meet\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\"/>" +
            "<region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\"/>" +
            "</layout></head><body>$body</body></smil>"
        return PduPart(Pdu.SMIL, xml.toByteArray(Charsets.UTF8), "smil.xml", "smil", "smil.xml", Charsets.MIB_UTF8)
    }

    private class Out {
        private val buf = ByteArrayOutputStream()
        fun bytes(): ByteArray = buf.toByteArray()
        fun byte(b: Int) = buf.write(b and 0xFF)
        fun bytes(b: ByteArray) = buf.write(b, 0, b.size)

        fun uintvar(v: Long) {
            val groups = ArrayList<Int>()
            var x = v
            groups.add((x and 0x7F).toInt())
            x = x ushr 7
            while (x > 0) { groups.add(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 }
            for (i in groups.indices.reversed()) byte(groups[i])
        }

        fun valueLength(n: Int) {
            if (n < 31) byte(n) else { byte(31); uintvar(n.toLong()) }
        }

        fun longInt(v: Long) {
            var x = v
            val tmp = ArrayList<Int>()
            do { tmp.add((x and 0xFF).toInt()); x = x ushr 8 } while (x > 0)
            byte(tmp.size)
            for (i in tmp.indices.reversed()) byte(tmp[i])
        }

        /** Entier court (< 128) sur un octet, sinon entier long. */
        fun integer(v: Long) = if (v in 0..127) byte(v.toInt() or 0x80) else longInt(v)

        fun text(s: String) {
            val b = s.toByteArray(Charsets.UTF8)
            if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 0x80) byte(0x7F)
            bytes(b); byte(0)
        }

        fun quoted(s: String) {
            byte(0x22); bytes(s.toByteArray(Charsets.UTF8)); byte(0)
        }

        /** Chaîne ASCII brute, ou longueur + jeu UTF-8 + texte dès qu'il y a des accents. */
        fun encodedString(s: String) {
            if (s.all { it.code in 32..126 }) { text(s); return }
            val v = Out().apply { byte(Charsets.MIB_UTF8 or 0x80); text(s) }.bytes()
            valueLength(v.size); bytes(v)
        }
    }
}
