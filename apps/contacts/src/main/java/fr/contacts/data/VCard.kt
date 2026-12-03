package fr.contacts.data

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * vCard : écriture en 3.0 (lue par tous les téléphones et Google), lecture des versions 2.1,
 * 3.0 et 4.0 (QUOTED-PRINTABLE, CHARSET, photos en base64). Kotlin pur, testé sur JVM.
 */
object VCard {
    // --- Écriture ---

    fun write(cards: List<Card>): String = buildString { cards.forEach { append(write(it)) } }

    fun write(c: Card): String {
        val out = StringBuilder()
        fun line(s: String) = out.append(fold(s)).append("\r\n")
        line("BEGIN:VCARD")
        line("VERSION:3.0")
        line("N:" + listOf(c.family, c.given, c.middle, c.prefix, c.suffix).joinToString(";") { esc(it) })
        line("FN:" + esc(c.displayName()))
        if (c.nickname.isNotBlank()) line("NICKNAME:" + esc(c.nickname))
        if (c.company.isNotBlank()) line("ORG:" + esc(c.company))
        if (c.title.isNotBlank()) line("TITLE:" + esc(c.title))
        c.phones.forEach { line("TEL" + typeParam(phoneTypes(it.type), it) + ":" + esc(it.value)) }
        c.emails.forEach { line("EMAIL;TYPE=INTERNET" + typeParam(emailTypes(it.type), it, prefix = ",") + ":" + esc(it.value)) }
        c.addresses.forEach { a ->
            // Adresse libre : rangée dans « rue », comme le font les téléphones Android.
            line("ADR" + typeParam(postalTypes(a.type), a) + ":;;" + esc(a.value) + ";;;;")
        }
        c.websites.forEach { line("URL:" + esc(it.value)) }
        c.events.forEach { e ->
            when (e.type) {
                Types.EVENT_BIRTHDAY -> line("BDAY:" + e.value)
                Types.EVENT_ANNIVERSARY -> line("ANNIVERSARY:" + e.value)
                else -> line("X-ANDROID-CUSTOM:vnd.android.cursor.item/contact_event;" + e.value + ";" + e.type + ";" + esc(e.label.orEmpty()) + ";;;;;;;;;;;;;")
            }
        }
        if (c.note.isNotBlank()) line("NOTE:" + esc(c.note))
        if (c.groups.isNotEmpty()) line("CATEGORIES:" + c.groups.joinToString(",") { esc(it) })
        if (c.starred) line("X-STARRED:1")
        c.photo?.let { line("PHOTO;ENCODING=b;TYPE=JPEG:" + B64.encode(it)) }
        line("END:VCARD")
        return out.toString()
    }

    private fun typeParam(types: String?, f: Field, prefix: String = ";TYPE="): String = when {
        f.type == Types.CUSTOM && !f.label.isNullOrBlank() -> (if (prefix == ",") "," else ";TYPE=") + "X-" + f.label.replace(Regex("[^\\p{L}0-9-]"), "-")
        types != null -> prefix + types
        else -> ""
    }

    private fun phoneTypes(t: Int) = when (t) {
        Types.PHONE_MOBILE -> "CELL"; Types.PHONE_HOME -> "HOME"; Types.PHONE_WORK -> "WORK"; Types.PHONE_MAIN -> "PREF"
        Types.PHONE_FAX_WORK -> "WORK,FAX"; Types.PHONE_FAX_HOME -> "HOME,FAX"; else -> "VOICE"
    }

    private fun emailTypes(t: Int) = when (t) { Types.EMAIL_HOME -> "HOME"; Types.EMAIL_WORK -> "WORK"; Types.EMAIL_MOBILE -> "CELL"; else -> null }
    private fun postalTypes(t: Int) = when (t) { Types.POSTAL_HOME -> "HOME"; Types.POSTAL_WORK -> "WORK"; else -> null }

    fun esc(s: String) = s.replace("\\", "\\\\").replace("\r\n", "\n").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    /** Lignes de 75 octets au plus, suites précédées d'une espace (sans couper un caractère UTF-8). */
    fun fold(s: String): String {
        if (s.toByteArray().size <= 75) return s
        val sb = StringBuilder()
        var bytes = 0
        var first = true
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = String(Character.toChars(cp))
            val n = ch.toByteArray().size
            val max = if (first) 75 else 74
            if (bytes + n > max) { sb.append("\r\n "); bytes = 0; first = false }
            sb.append(ch); bytes += n
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    // --- Lecture ---

    private class Prop(val name: String, val params: Map<String, List<String>>, val value: String) {
        val rawTypes: List<String> get() = params["TYPE"].orEmpty() + params[""].orEmpty()
        val types: List<String> get() = rawTypes.map { it.uppercase() }
        /** Libellé personnalisé « X-Chalet » → « Chalet » (casse d'origine). */
        val custom: String? get() = rawTypes.firstOrNull { it.startsWith("X-", true) }?.substring(2)?.replace('-', ' ')
    }

    fun read(text: String): List<Card> {
        val cards = ArrayList<Card>()
        var current: Card? = null
        for (raw in unfold(text)) {
            val p = parse(raw) ?: continue
            when {
                p.name == "BEGIN" && p.value.equals("VCARD", true) -> current = Card()
                p.name == "END" && p.value.equals("VCARD", true) -> { current?.let { if (!it.isEmpty() || it.phones.isNotEmpty() || it.emails.isNotEmpty()) cards += it }; current = null }
                current != null -> apply(current, p)
            }
        }
        return cards
    }

    /** Joint les lignes repliées (espace ou tabulation en tête) et les suites QUOTED-PRINTABLE (« = » final). */
    private fun unfold(text: String): List<String> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<String>()
        for (l in lines) {
            val prev = out.lastOrNull()
            when {
                prev != null && (l.startsWith(" ") || l.startsWith("\t")) -> out[out.size - 1] = prev + l.substring(1)
                prev != null && prev.contains("QUOTED-PRINTABLE", true) && prev.endsWith("=") -> out[out.size - 1] = prev.dropLast(1) + l
                else -> out += l
            }
        }
        return out.filter { it.isNotBlank() }
    }

    private fun parse(line: String): Prop? {
        // Le nom et les paramètres s'arrêtent au premier « : » hors guillemets.
        var quoted = false
        var colon = -1
        for ((i, ch) in line.withIndex()) {
            if (ch == '"') quoted = !quoted
            if (ch == ':' && !quoted) { colon = i; break }
        }
        if (colon < 0) return null
        val head = line.substring(0, colon).split(';')
        val name = head[0].substringAfter('.').uppercase() // « item1.TEL » → TEL
        val params = HashMap<String, MutableList<String>>()
        head.drop(1).forEach { prm ->
            val k = if ('=' in prm) prm.substringBefore('=').uppercase() else ""
            val v = if ('=' in prm) prm.substringAfter('=') else prm
            params.getOrPut(k) { ArrayList() }.addAll(v.trim('"').split(','))
        }
        var value = line.substring(colon + 1)
        val enc = params["ENCODING"]?.firstOrNull()?.uppercase() ?: params[""]?.firstOrNull { it.equals("QUOTED-PRINTABLE", true) }?.uppercase()
        if (enc == "QUOTED-PRINTABLE") {
            val cs = params["CHARSET"]?.firstOrNull()?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
            value = qp(value, cs)
        }
        return Prop(name, params, value)
    }

    private fun qp(s: String, cs: Charset): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=' && i + 2 < s.length) {
                val hex = s.substring(i + 1, i + 3)
                val b = hex.toIntOrNull(16)
                if (hex.length == 2 && b != null) { out.write(b); i += 3; continue }
            }
            out.write(c.toString().toByteArray(cs))
            i++
        }
        return String(out.toByteArray(), cs)
    }

    /** Valeur découpée par « ; » (ou [sep]) non échappés, puis déséchappée. */
    private fun split(v: String, sep: Char = ';'): List<String> {
        val parts = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) {
                when (val n = v[i + 1]) { 'n', 'N' -> sb.append('\n'); else -> sb.append(n) }
                i += 2; continue
            }
            if (c == sep) { parts += sb.toString(); sb.clear() } else sb.append(c)
            i++
        }
        parts += sb.toString()
        return parts
    }

    private fun unesc(v: String) = split(v, '\u0000').first()

    private fun apply(c: Card, p: Prop) {
        val t = p.types
        when (p.name) {
            "N" -> {
                val n = split(p.value)
                c.family = n.getOrElse(0) { "" }; c.given = n.getOrElse(1) { "" }; c.middle = n.getOrElse(2) { "" }
                c.prefix = n.getOrElse(3) { "" }; c.suffix = n.getOrElse(4) { "" }
            }
            "FN" -> c.formatted = unesc(p.value)
            "NICKNAME" -> c.nickname = unesc(p.value)
            "ORG" -> c.company = split(p.value).filter { it.isNotBlank() }.joinToString(", ")
            "TITLE" -> c.title = unesc(p.value)
            "NOTE" -> c.note = unesc(p.value)
            "TEL" -> {
                val v = unesc(p.value).removePrefix("tel:").trim()
                if (v.isEmpty()) return
                val fax = "FAX" in t
                val type = when {
                    p.custom != null -> Types.CUSTOM
                    fax && "HOME" in t -> Types.PHONE_FAX_HOME
                    fax -> Types.PHONE_FAX_WORK
                    "CELL" in t || "MOBILE" in t -> Types.PHONE_MOBILE
                    "HOME" in t -> Types.PHONE_HOME
                    "WORK" in t -> Types.PHONE_WORK
                    "PREF" in t || "MAIN" in t -> Types.PHONE_MAIN
                    t.isEmpty() || "VOICE" in t -> Types.PHONE_MOBILE
                    else -> Types.PHONE_OTHER
                }
                c.phones += Field(v, type, p.custom)
            }
            "EMAIL" -> {
                val v = unesc(p.value).trim()
                if (v.isEmpty()) return
                val type = when {
                    p.custom != null -> Types.CUSTOM
                    "HOME" in t -> Types.EMAIL_HOME; "WORK" in t -> Types.EMAIL_WORK; "CELL" in t -> Types.EMAIL_MOBILE
                    else -> Types.EMAIL_OTHER
                }
                c.emails += Field(v, type, p.custom)
            }
            "ADR" -> {
                val a = split(p.value)
                val street = listOf(a.getOrElse(0) { "" }, a.getOrElse(1) { "" }, a.getOrElse(2) { "" }).filter { it.isNotBlank() }.joinToString("\n")
                val city = listOf(a.getOrElse(5) { "" }, a.getOrElse(3) { "" }).filter { it.isNotBlank() }.joinToString(" ")
                val text = listOf(street, city, a.getOrElse(4) { "" }, a.getOrElse(6) { "" }).filter { it.isNotBlank() }.joinToString("\n")
                if (text.isBlank()) return
                val type = when {
                    p.custom != null -> Types.CUSTOM
                    "HOME" in t -> Types.POSTAL_HOME; "WORK" in t -> Types.POSTAL_WORK; else -> Types.POSTAL_OTHER
                }
                c.addresses += Field(text, type, p.custom)
            }
            "URL" -> unesc(p.value).trim().takeIf { it.isNotEmpty() }?.let { c.websites += Field(it, Types.WEBSITE_OTHER) }
            "BDAY" -> Birthdays.parse(p.value)?.let { c.events += Field(Birthdays.format(it), Types.EVENT_BIRTHDAY) }
            "ANNIVERSARY", "X-ANNIVERSARY" -> Birthdays.parse(p.value)?.let { c.events += Field(Birthdays.format(it), Types.EVENT_ANNIVERSARY) }
            "X-ANDROID-CUSTOM" -> {
                val a = split(p.value)
                if (a.firstOrNull() == "vnd.android.cursor.item/contact_event") {
                    Birthdays.parse(a.getOrNull(1))?.let { d ->
                        val type = a.getOrNull(2)?.toIntOrNull() ?: Types.EVENT_OTHER
                        c.events += Field(Birthdays.format(d), type, a.getOrNull(3)?.takeIf { it.isNotBlank() })
                    }
                } else if (a.firstOrNull() == "vnd.android.cursor.item/nickname" && c.nickname.isBlank()) {
                    c.nickname = a.getOrElse(1) { "" }
                }
            }
            "CATEGORIES" -> split(p.value, ',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { if (it !in c.groups) c.groups += it }
            "X-STARRED" -> c.starred = p.value.trim() == "1"
            "PHOTO" -> {
                val v = p.value.trim()
                val b64 = when {
                    v.startsWith("data:") -> v.substringAfter("base64,", "")
                    p.params["ENCODING"]?.any { it.equals("b", true) || it.equals("BASE64", true) } == true || p.params[""]?.any { it.equals("BASE64", true) } == true -> v
                    else -> ""
                }
                if (b64.isNotEmpty()) c.photo = B64.decode(b64)
            }
        }
    }
}
