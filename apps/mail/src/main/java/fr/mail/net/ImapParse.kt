package fr.mail.net

import fr.mail.mime.Codec
import fr.mail.mime.Mime
import fr.mail.mime.Node
import fr.mail.mime.Part

/** Valeur d'une réponse IMAP : atome, chaîne (entre guillemets ou littéral), liste, NIL. */
sealed class V {
    data class Atom(val s: String) : V()
    class Str(val b: ByteArray) : V() {
        val text: String get() = Codec.guess(b)
        override fun toString() = "Str($text)"
    }
    data class Lst(val items: List<V>) : V()
    data object Nil : V()

    /** Texte d'un atome ou d'une chaîne ; null pour NIL ou une liste. */
    val str: String? get() = when (this) { is Atom -> s; is Str -> text; else -> null }
    val list: List<V> get() = (this as? Lst)?.items ?: emptyList()
}

/** Analyse des réponses IMAP (RFC 3501). Kotlin pur. */
object ImapParse {
    /**
     * Découpe une réponse complète (littéraux « {n} » inclus) en valeurs. Les atomes gardent les
     * crochets : « BODY[HEADER.FIELDS (DATE)] » est un seul atome, « <0> » éventuel compris.
     */
    fun values(b: ByteArray, start: Int = 0): List<V> {
        val p = Reader(b, start)
        val out = ArrayList<V>()
        while (true) {
            p.skipSpaces()
            if (p.end()) break
            out += p.value() ?: break
        }
        return out
    }

    private class Reader(val b: ByteArray, var i: Int) {
        fun end() = i >= b.size
        fun skipSpaces() { while (i < b.size && (b[i] == ' '.code.toByte() || b[i] == '\r'.code.toByte() || b[i] == '\n'.code.toByte())) i++ }

        fun value(): V? {
            skipSpaces()
            if (end()) return null
            return when (b[i].toInt().toChar()) {
                '(' -> {
                    i++
                    val items = ArrayList<V>()
                    while (true) {
                        skipSpaces()
                        if (end()) break
                        if (b[i] == ')'.code.toByte()) { i++; break }
                        items += value() ?: break
                    }
                    V.Lst(items)
                }
                ')' -> { i++; null }
                '"' -> {
                    i++
                    val out = java.io.ByteArrayOutputStream()
                    while (i < b.size && b[i] != '"'.code.toByte()) {
                        if (b[i] == '\\'.code.toByte() && i + 1 < b.size) i++
                        out.write(b[i].toInt()); i++
                    }
                    i++
                    V.Str(out.toByteArray())
                }
                '{' -> {
                    val close = indexOf('}'.code.toByte(), i)
                    val n = String(b, i + 1, close - i - 1, Charsets.ISO_8859_1).trimEnd('+').toIntOrNull() ?: 0
                    i = close + 1
                    if (i < b.size && b[i] == '\r'.code.toByte()) i++
                    if (i < b.size && b[i] == '\n'.code.toByte()) i++
                    val end = minOf(b.size, i + n)
                    val s = b.copyOfRange(i, end)
                    i = end
                    V.Str(s)
                }
                else -> {
                    val sb = StringBuilder()
                    var bracket = 0
                    while (i < b.size) {
                        val c = (b[i].toInt() and 255).toChar()
                        if (bracket == 0 && (c == ' ' || c == '(' || c == ')' || c == '\r' || c == '\n')) break
                        if (c == '[') bracket++
                        if (c == ']') bracket--
                        sb.append(c); i++
                        // « BODY[...]<0> » : l'origine fait partie de l'atome
                    }
                    val s = String(sb.toString().toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                    if (s.equals("NIL", true)) V.Nil else V.Atom(s)
                }
            }
        }

        private fun indexOf(c: Byte, from: Int): Int {
            var k = from
            while (k < b.size && b[k] != c) k++
            return k
        }
    }

    /** Éléments d'un FETCH : « UID 12 FLAGS (\Seen) BODY[1] {3}… » → clé (majuscules, origine « <n> » retirée) → valeur. */
    fun fetchItems(list: List<V>): Map<String, V> {
        val out = HashMap<String, V>()
        var k = 0
        while (k + 1 < list.size) {
            val key = (list[k].str ?: "").uppercase().replace(Regex("<\\d+>$"), "")
            out[key] = list[k + 1]
            k += 2
        }
        return out
    }

    /** Ligne de statut « [UIDVALIDITY 123] » : code et argument. */
    fun code(line: String): Pair<String, String>? {
        val m = Regex("\\[([A-Z-]+)(?: ([^\\]]*))?\\]").find(line) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /** Nom de dossier IMAP (UTF-7 modifié, RFC 3501 §5.1.3) → texte. */
    fun decodeFolder(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val end = s.indexOf('-', i + 1)
                if (end < 0) { sb.append(s.substring(i)); break }
                if (end == i + 1) sb.append('&')
                else {
                    val bytes = Codec.unbase64(s.substring(i + 1, end).replace(',', '/'))
                    sb.append(String(bytes, Charsets.UTF_16BE))
                }
                i = end + 1
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    fun encodeFolder(s: String): String {
        val sb = StringBuilder()
        val pending = StringBuilder()
        fun flush() {
            if (pending.isEmpty()) return
            sb.append('&').append(Codec.base64(pending.toString().toByteArray(Charsets.UTF_16BE), pad = false).replace('/', ',')).append('-')
            pending.setLength(0)
        }
        for (c in s) {
            if (c.code in 0x20..0x7E) {
                flush()
                if (c == '&') sb.append("&-") else sb.append(c)
            } else pending.append(c)
        }
        flush()
        return sb.toString()
    }

    /** Chaîne IMAP entre guillemets (sans littéral) : valable si ASCII sans retour à la ligne. */
    fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * BODYSTRUCTURE → arbre de parties. Numérotation IMAP : un message non multipart a une seule
     * partie « 1 » ; les enfants d'un multipart sont « n », « n.m »…
     */
    fun structure(v: V): Node = node(v, "", top = true)

    private fun node(v: V, id: String, top: Boolean): Node {
        val items = v.list
        if (items.isNotEmpty() && items[0] is V.Lst) {
            val children = ArrayList<Node>()
            var k = 0
            while (k < items.size && items[k] is V.Lst) {
                val childId = if (id.isEmpty()) "${k + 1}" else "$id.${k + 1}"
                children += node(items[k], childId, top = false)
                k++
            }
            val subtype = items.getOrNull(k)?.str?.lowercase() ?: "mixed"
            return Node.Multi(subtype, children)
        }
        val leafId = if (top) "1" else id
        val type = (items.getOrNull(0)?.str ?: "text").lowercase() + "/" + (items.getOrNull(1)?.str ?: "plain").lowercase()
        val params = params(items.getOrNull(2))
        val cid = items.getOrNull(3)?.str?.trim()?.removePrefix("<")?.removeSuffix(">")
        val encoding = items.getOrNull(5)?.str?.lowercase()
        val size = items.getOrNull(6)?.str?.toLongOrNull() ?: 0
        // Champs d'extension : après « lines » pour text/*, après envelope/body/lines pour message/rfc822
        val extStart = when {
            type.startsWith("text/") -> 8
            type == "message/rfc822" -> 10
            else -> 7
        }
        // md5 puis disposition
        val disp = items.getOrNull(extStart + 1)
        val dispType = disp?.list?.getOrNull(0)?.str?.lowercase()
        val dispParams = params(disp?.list?.getOrNull(1))
        val name = dispParams["filename"] ?: params["name"]
        return Node.Leaf(
            Part(
                id = leafId, type = type, charset = params["charset"], encoding = encoding, size = size,
                name = name, cid = cid, attachment = dispType == "attachment" || type == "message/rfc822",
            ),
        )
    }

    /** Liste de paramètres (« ("CHARSET" "utf-8" "NAME" "a.pdf") ») ; RFC 2231 et mots encodés décodés. */
    private fun params(v: V?): Map<String, String> {
        val l = v?.list ?: return emptyMap()
        if (l.isEmpty()) return emptyMap()
        // On reconstruit un en-tête pour réutiliser le décodage RFC 2231 de Mime.value.
        val sb = StringBuilder("x")
        var k = 0
        while (k + 1 < l.size) {
            val key = l[k].str ?: ""
            val value = l[k + 1].str ?: ""
            sb.append("; ").append(key).append('=')
            if (key.endsWith("*")) sb.append(value) else sb.append('"').append(value.replace("\\", "\\\\").replace("\"", "\\\"")).append('"')
            k += 2
        }
        return Mime.value(sb.toString()).params
    }
}
