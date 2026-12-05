package fr.mail.mime

import java.io.ByteArrayOutputStream

/** Une adresse : « Nom <adresse> ». */
data class Address(val name: String, val email: String) {
    /** Nom s'il y en a un, sinon l'adresse. */
    val display: String get() = name.ifBlank { email }

    /** Forme d'en-tête, nom encodé si besoin : « "Dupont, Marie" <m@x.fr> ». */
    fun header(): String {
        if (name.isBlank()) return email
        val n = if (name.any { it.code > 126 }) Mime.encodeWord(name)
        else if (name.any { it in "()<>[]:;@\\,.\"" }) "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        else name
        return "$n <$email>"
    }

    override fun toString() = if (name.isBlank()) email else "$name <$email>"
}

/** Valeur du premier en-tête de ce nom (casse ignorée). */
fun List<Pair<String, String>>.header(name: String): String? = firstOrNull { it.first.equals(name, true) }?.second

/** Un en-tête Content-Type ou Content-Disposition : valeur et paramètres (noms en minuscules). */
data class HeaderValue(val value: String, val params: Map<String, String>)

/** En-têtes et corps (MIME), Kotlin pur. */
object Mime {
    /** Sépare en-têtes et corps : texte des en-têtes (octets tels quels) et position du corps. */
    fun split(raw: ByteArray): Pair<ByteArray, Int> {
        var i = 0
        while (i < raw.size) {
            if (raw[i] == '\n'.code.toByte()) {
                if (i + 1 < raw.size && raw[i + 1] == '\n'.code.toByte()) return raw.copyOfRange(0, i + 1) to i + 2
                if (i + 2 < raw.size && raw[i + 1] == '\r'.code.toByte() && raw[i + 2] == '\n'.code.toByte()) return raw.copyOfRange(0, i + 1) to i + 3
            }
            i++
        }
        return raw to raw.size
    }

    /** En-têtes dépliés, dans l'ordre ; les octets 8 bits sont lus en UTF-8 (ou Windows-1252). */
    fun headers(raw: ByteArray): List<Pair<String, String>> = headers(Codec.guess(raw))

    fun headers(text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var name: String? = null
        val value = StringBuilder()
        fun flush() { name?.let { out += it to value.toString().trim() }; name = null; value.setLength(0) }
        for (line in text.replace("\r\n", "\n").split('\n')) {
            if (line.isEmpty()) { flush(); break }
            if ((line[0] == ' ' || line[0] == '\t') && name != null) {
                value.append(' ').append(line.trim())
            } else {
                flush()
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                name = line.substring(0, colon).trim()
                value.append(line.substring(colon + 1))
            }
        }
        flush()
        return out
    }

    private val WORD = Regex("=\\?([^?\\s]+)\\?([bBqQ])\\?([^?\\s]*)\\?=")

    /** Décode les mots encodés (RFC 2047) : « =?UTF-8?Q?=C3=A9t=C3=A9?= » → « été ». */
    fun decode(s: String): String {
        if (!s.contains("=?")) return s
        val sb = StringBuilder()
        var last = 0
        var lastWasWord = false
        // Octets en attente : des mots voisins du même jeu peuvent couper un caractère en deux.
        val pending = ByteArrayOutputStream()
        var pendingCharset: String? = null
        fun flushPending() {
            if (pending.size() > 0) sb.append(String(pending.toByteArray(), Codec.charset(pendingCharset)))
            pending.reset(); pendingCharset = null
        }
        for (m in WORD.findAll(s)) {
            val between = s.substring(last, m.range.first)
            // Les blancs entre deux mots encodés disparaissent.
            if (!(lastWasWord && between.isBlank())) { flushPending(); sb.append(between) }
            val charset = m.groupValues[1].substringBefore('*') // RFC 2231 : =?UTF-8*fr?...
            val bytes = if (m.groupValues[2].equals("B", true)) Codec.unbase64(m.groupValues[3]) else Codec.unqp(m.groupValues[3], header = true)
            if (pendingCharset != null && !pendingCharset.equals(charset, true)) flushPending()
            pendingCharset = charset
            pending.write(bytes, 0, bytes.size)
            last = m.range.last + 1
            lastWasWord = true
        }
        flushPending()
        sb.append(s.substring(last))
        return sb.toString()
    }

    /** Encode un texte d'en-tête si besoin (mots encodés base64 UTF-8 de 75 caractères au plus). */
    fun encode(s: String): String = if (s.all { it.code in 32..126 }) s else encodeWord(s)

    fun encodeWord(s: String): String {
        val words = ArrayList<String>()
        val chunk = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = String(Character.toChars(cp))
            val n = ch.toByteArray(Charsets.UTF_8).size
            if (bytes + n > 45) { words += chunk.toString(); chunk.setLength(0); bytes = 0 }
            chunk.append(ch); bytes += n
            i += Character.charCount(cp)
        }
        if (chunk.isNotEmpty()) words += chunk.toString()
        return words.joinToString(" ") { "=?UTF-8?B?" + Codec.base64(it.toByteArray(Charsets.UTF_8)) + "?=" }
    }

    /**
     * « text/plain; charset="utf-8"; name*=UTF-8''%C3%A9t%C3%A9.pdf » : valeur et paramètres,
     * y compris les paramètres RFC 2231 découpés (name*0*, name*1*…) et les mots encodés.
     */
    fun value(header: String?): HeaderValue {
        if (header == null) return HeaderValue("", emptyMap())
        val parts = splitParams(header)
        val value = parts.firstOrNull()?.trim()?.lowercase().orEmpty()
        val raw = LinkedHashMap<String, String>()
        for (p in parts.drop(1)) {
            val eq = p.indexOf('=')
            if (eq <= 0) continue
            val k = p.substring(0, eq).trim().lowercase()
            var v = p.substring(eq + 1).trim()
            if (v.length >= 2 && v.startsWith('"') && v.endsWith('"')) v = v.substring(1, v.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
            raw[k] = v
        }
        val out = LinkedHashMap<String, String>()
        // Paramètres découpés : name*0*=UTF-8''a, name*1*=b → name
        val pieces = HashMap<String, java.util.TreeMap<Int, Pair<String, Boolean>>>()
        for ((k, v) in raw) {
            val m = Regex("^([^*]+)\\*(\\d+)(\\*?)$").find(k)
            if (m != null) {
                pieces.getOrPut(m.groupValues[1]) { java.util.TreeMap() }[m.groupValues[2].toInt()] = v to (m.groupValues[3] == "*")
            } else if (k.endsWith("*")) {
                out[k.dropLast(1)] = ext(v, null).first
            } else if (k !in out) {
                out[k] = decode(v)
            }
        }
        for ((name, map) in pieces) {
            var charset: String? = null
            val bytes = ByteArrayOutputStream()
            for ((idx, pair) in map) {
                val (v, encoded) = pair
                if (encoded) {
                    val (_, b, cs) = ext(v, charset, first = idx == map.firstKey())
                    if (cs != null) charset = cs
                    bytes.write(b, 0, b.size)
                } else {
                    val b = v.toByteArray(Charsets.UTF_8); bytes.write(b, 0, b.size)
                }
            }
            out[name] = String(bytes.toByteArray(), Codec.charset(charset))
        }
        return HeaderValue(value, out)
    }

    /** Valeur étendue RFC 2231 : « UTF-8'fr'%C3%A9 » → texte, octets, jeu de caractères. */
    private fun ext(v: String, charset: String?, first: Boolean = true): Triple<String, ByteArray, String?> {
        var cs = charset
        var data = v
        if (first) {
            val q1 = v.indexOf('\'')
            val q2 = if (q1 >= 0) v.indexOf('\'', q1 + 1) else -1
            if (q1 >= 0 && q2 > q1) { cs = v.substring(0, q1).ifEmpty { null }; data = v.substring(q2 + 1) }
        }
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < data.length) {
            val c = data[i]
            if (c == '%' && i + 2 < data.length) {
                val h = data.substring(i + 1, i + 3).toIntOrNull(16)
                if (h != null) { out.write(h); i += 3; continue }
            }
            val b = c.toString().toByteArray(Charsets.UTF_8); out.write(b, 0, b.size); i++
        }
        val b = out.toByteArray()
        return Triple(String(b, Codec.charset(cs)), b, cs)
    }

    /** Découpe aux « ; » hors guillemets. */
    private fun splitParams(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && quoted && i + 1 < s.length -> { sb.append(c).append(s[i + 1]); i++ }
                c == '"' -> { quoted = !quoted; sb.append(c) }
                c == ';' && !quoted -> { out += sb.toString(); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotBlank()) out += sb.toString()
        return out
    }

    /**
     * Liste d'adresses d'un en-tête From, To, Cc… : noms entre guillemets ou encodés, commentaires,
     * groupes (« Équipe: a@x, b@y; »), virgules dans les noms.
     */
    fun addresses(header: String?): List<Address> {
        if (header.isNullOrBlank()) return emptyList()
        val out = ArrayList<Address>()
        for (item in splitAddresses(header)) {
            var s = item.trim()
            // Groupe : « nom: a, b; » → on garde les adresses
            val colon = s.indexOf(':')
            if (colon >= 0 && !s.substring(0, colon).contains('<') && !s.substring(0, colon).contains('"') && !s.substring(0, colon).contains('@')) {
                s = s.substring(colon + 1).trim()
            }
            s = s.trimEnd(';').trim()
            if (s.isEmpty()) continue
            val lt = s.lastIndexOf('<')
            val gt = s.lastIndexOf('>')
            if (lt >= 0 && gt > lt) {
                val email = s.substring(lt + 1, gt).trim().removePrefix("mailto:")
                var name = s.substring(0, lt).trim()
                name = unquote(name)
                out += Address(decode(name).trim(), email)
            } else {
                // « a@b (Nom) » ou « a@b »
                val paren = s.indexOf('(')
                val email = (if (paren >= 0) s.substring(0, paren) else s).trim().trim('"')
                val name = if (paren >= 0) s.substring(paren + 1).substringBeforeLast(')') else ""
                if (email.contains('@')) out += Address(decode(name).trim(), email)
            }
        }
        return out
    }

    private fun unquote(s: String): String {
        if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) return s.substring(1, s.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        return s
    }

    /** Découpe aux virgules hors guillemets, chevrons et parenthèses ; un « ; » ferme un groupe. */
    private fun splitAddresses(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var angle = 0
        var paren = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && quoted && i + 1 < s.length -> { sb.append(c).append(s[i + 1]); i++ }
                c == '"' -> { quoted = !quoted; sb.append(c) }
                quoted -> sb.append(c)
                c == '<' -> { angle++; sb.append(c) }
                c == '>' -> { angle = maxOf(0, angle - 1); sb.append(c) }
                c == '(' -> { paren++; sb.append(c) }
                c == ')' -> { paren = maxOf(0, paren - 1); sb.append(c) }
                (c == ',' || c == ';') && angle == 0 && paren == 0 -> { out += sb.toString(); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotBlank()) out += sb.toString()
        return out
    }

    /** Identifiants de message d'un en-tête References ou In-Reply-To : « <a@b> <c@d> ». */
    fun ids(header: String?): List<String> =
        if (header.isNullOrBlank()) emptyList() else Regex("<([^<>\\s]+)>").findAll(header).map { it.groupValues[1] }.toList()
            .ifEmpty { header.trim().split(Regex("\\s+")).filter { it.contains('@') } }

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** Date d'un en-tête Date (RFC 5322, tolérante) en millisecondes ; null si illisible. */
    fun date(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.replace(Regex("\\([^)]*\\)"), " ").replace(",", " ").trim().split(Regex("\\s+"))
        var day = -1; var month = -1; var year = -1; var h = 0; var mi = 0; var sec = 0; var zone = 0
        var gotTime = false
        for (tok in t) {
            val low = tok.lowercase()
            when {
                low.length >= 3 && MONTHS.indexOf(low.take(3)) >= 0 && month < 0 && !low[0].isDigit() -> month = MONTHS.indexOf(low.take(3))
                tok.contains(':') && !gotTime -> {
                    val p = tok.split(':')
                    h = p.getOrNull(0)?.toIntOrNull() ?: 0; mi = p.getOrNull(1)?.toIntOrNull() ?: 0; sec = p.getOrNull(2)?.toIntOrNull() ?: 0
                    gotTime = true
                }
                (tok.startsWith('+') || tok.startsWith('-')) && tok.length == 5 && tok.drop(1).all { it.isDigit() } -> {
                    val v = tok.drop(1).toInt()
                    zone = (v / 100 * 60 + v % 100) * (if (tok[0] == '-') -1 else 1)
                }
                low in ZONES -> zone = ZONES[low]!!
                tok.all { it.isDigit() } -> {
                    val v = tok.toInt()
                    when {
                        day < 0 && tok.length <= 2 -> day = v
                        year < 0 -> year = if (tok.length <= 2) (if (v < 50) 2000 + v else 1900 + v) else v
                    }
                }
            }
        }
        if (day < 1 || month < 0 || year < 1970) return null
        val days = daysFromCivil(year, month + 1, day)
        return ((days * 86400L + h * 3600L + mi * 60L + sec) - zone * 60L) * 1000L
    }

    private val ZONES = mapOf("gmt" to 0, "ut" to 0, "utc" to 0, "z" to 0, "est" to -300, "edt" to -240, "cst" to -360, "cdt" to -300,
        "mst" to -420, "mdt" to -360, "pst" to -480, "pdt" to -420, "cet" to 60, "cest" to 120)

    /** Jours depuis le 1er janvier 1970 (calendrier grégorien). */
    fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    /** Date au format des en-têtes : « Sat, 05 Dec 2026 14:03:09 +0100 ». */
    fun formatDate(ms: Long, offsetMin: Int): String {
        val local = ms / 1000 + offsetMin * 60L
        val days = Math.floorDiv(local, 86400L)
        val secs = Math.floorMod(local, 86400L)
        // Inverse de daysFromCivil
        val z = days + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        val wd = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")[Math.floorMod(days, 7L).toInt()]
        val sign = if (offsetMin < 0) '-' else '+'
        val o = Math.abs(offsetMin)
        return "%s, %02d %s %d %02d:%02d:%02d %c%02d%02d".format(java.util.Locale.ROOT, wd, d, MONTHS[(m - 1).toInt()].replaceFirstChar { it.uppercase() }, y,
            secs / 3600, secs / 60 % 60, secs % 60, sign, o / 60, o % 60)
    }
}
