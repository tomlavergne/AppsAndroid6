package fr.mail.mime

/**
 * Analyse d'un message complet (RFC 822 + MIME) : en-têtes, arbre des parties numérotées comme
 * en IMAP, et contenu (encore encodé) de chaque feuille. Sert quand le serveur ne donne pas de
 * BODYSTRUCTURE lisible, et pour ouvrir un .eml.
 */
class ParsedMessage(val headers: List<Pair<String, String>>, val root: Node, private val bodies: Map<String, ByteArray>) {
    /** Contenu décodé (transfert) d'une partie. */
    fun bytes(p: Part): ByteArray = Codec.transfer(bodies[p.id] ?: ByteArray(0), p.encoding)

    fun text(p: Part): String = String(bytes(p), Codec.charset(p.charset))
}

object MimeParser {
    fun parse(raw: ByteArray): ParsedMessage {
        val bodies = HashMap<String, ByteArray>()
        val (head, start) = Mime.split(raw)
        val headers = Mime.headers(head)
        val root = node(headers, raw, start, raw.size, "", bodies, top = true)
        return ParsedMessage(headers, root, bodies)
    }

    private fun node(
        headers: List<Pair<String, String>>, raw: ByteArray, from: Int, to: Int, id: String,
        bodies: MutableMap<String, ByteArray>, top: Boolean,
    ): Node {
        val ct = Mime.value(headers.header("Content-Type") ?: "text/plain")
        val type = ct.value.ifEmpty { "text/plain" }
        if (type.startsWith("multipart/")) {
            val boundary = ct.params["boundary"]
            if (boundary != null) {
                val children = split(raw, from, to, boundary).mapIndexed { i, (s, e) ->
                    val (h, bodyStart) = Mime.split(raw.copyOfRange(s, e))
                    val childId = if (id.isEmpty()) "${i + 1}" else "$id.${i + 1}"
                    node(Mime.headers(h), raw, s + bodyStart, e, childId, bodies, top = false)
                }
                return Node.Multi(type.substringAfter('/'), children)
            }
        }
        val leafId = if (top) "1" else id
        val disp = Mime.value(headers.header("Content-Disposition"))
        val name = disp.params["filename"] ?: ct.params["name"]
        bodies[leafId] = raw.copyOfRange(from.coerceAtMost(to), to)
        return Node.Leaf(
            Part(
                id = leafId, type = type, charset = ct.params["charset"], encoding = headers.header("Content-Transfer-Encoding")?.lowercase(),
                size = (to - from).toLong(), name = name?.let { Mime.decode(it) },
                cid = headers.header("Content-ID")?.trim()?.removePrefix("<")?.removeSuffix(">"),
                attachment = disp.value == "attachment" || type == "message/rfc822",
            ),
        )
    }

    /** Bornes [début, fin) des parties entre les délimiteurs « --boundary ». */
    private fun split(raw: ByteArray, from: Int, to: Int, boundary: String): List<Pair<Int, Int>> {
        val delim = "--$boundary".toByteArray(Charsets.ISO_8859_1)
        val out = ArrayList<Pair<Int, Int>>()
        var partStart = -1
        var i = from
        while (i < to) {
            // Début de ligne ?
            if ((i == from || raw[i - 1] == '\n'.code.toByte()) && matches(raw, i, to, delim)) {
                var end = i
                // La fin de ligne qui précède le délimiteur appartient au délimiteur.
                if (end > from && raw[end - 1] == '\n'.code.toByte()) end--
                if (end > from && raw[end - 1] == '\r'.code.toByte()) end--
                if (partStart >= 0) out += partStart to maxOf(partStart, end)
                val after = i + delim.size
                val closing = after + 1 < to && raw[after] == '-'.code.toByte() && raw[after + 1] == '-'.code.toByte()
                if (closing) return out
                // Sauter jusqu'à la fin de la ligne du délimiteur
                var j = after
                while (j < to && raw[j] != '\n'.code.toByte()) j++
                partStart = j + 1
                i = partStart
                continue
            }
            i++
        }
        if (partStart in 0 until to) out += partStart to to
        return out
    }

    private fun matches(raw: ByteArray, at: Int, to: Int, d: ByteArray): Boolean {
        if (at + d.size > to) return false
        for (k in d.indices) if (raw[at + k] != d[k]) return false
        return true
    }
}
