package fr.mail.net

import fr.mail.mime.Codec
import java.io.ByteArrayOutputStream
import java.io.Closeable

/** Identifiants : mot de passe, ou jeton OAuth (XOAUTH2). */
sealed class Login(val user: String) {
    class Password(user: String, val password: String) : Login(user)
    class Token(user: String, val token: String) : Login(user)

    /** Chaîne SASL XOAUTH2 (Gmail, Outlook), en base64. */
    fun xoauth2(): String = Codec.base64("user=$user\u0001auth=Bearer ${(this as Token).token}\u0001\u0001".toByteArray(Charsets.UTF_8))

    /** Chaîne SASL PLAIN, en base64. */
    fun plain(): String = Codec.base64("\u0000$user\u0000${(this as Password).password}".toByteArray(Charsets.UTF_8))
}

/** Une réponse non étiquetée (« * … ») : numéro éventuel, mot-clé, valeurs. */
class Untagged(val raw: ByteArray) {
    val values: List<V> by lazy { ImapParse.values(raw, 2) }
    val text: String get() = String(raw, Charsets.UTF_8)
}

data class FolderInfo(val raw: String, val name: String, val delimiter: String?, val flags: Set<String>) {
    val selectable get() = "\\noselect" !in flags && "\\nonexistent" !in flags
}

data class Selected(val exists: Int, val uidValidity: Long, val uidNext: Long)

class Fetched(val uid: Long, val items: Map<String, V>)

/** Client IMAP (RFC 3501) minimal et sûr : commandes étiquetées, littéraux, TLS obligatoire. */
class Imap(host: String, port: Int, security: Security) : Closeable {
    private val conn = Conn(host, port, security)
    private var tag = 0
    var caps: Set<String> = emptySet()
        private set

    init {
        val greet = conn.readLine()
        if (!greet.startsWith("* OK") && !greet.startsWith("* PREAUTH")) throw MailException("Réponse inattendue du serveur : $greet")
        ImapParse.code(greet)?.takeIf { it.first == "CAPABILITY" }?.let { caps = it.second.uppercase().split(' ').toSet() }
        if (security == Security.STARTTLS) {
            if (caps.isEmpty()) capability()
            if ("STARTTLS" !in caps) throw MailException("Le serveur ne propose pas de connexion sécurisée (STARTTLS)")
            run("STARTTLS")
            conn.upgrade()
            caps = emptySet()
        }
    }

    fun has(cap: String) = cap.uppercase() in caps

    fun capability() {
        caps = run("CAPABILITY").firstOrNull { it.text.startsWith("* CAPABILITY") }
            ?.text?.removePrefix("* CAPABILITY")?.trim()?.uppercase()?.split(' ')?.toSet() ?: emptySet()
    }

    fun login(login: Login) {
        if (caps.isEmpty()) capability()
        try {
            when (login) {
                is Login.Token -> run("AUTHENTICATE XOAUTH2 " + login.xoauth2(), onContinue = { conn.writeLine("") })
                is Login.Password ->
                    if ("AUTH=PLAIN" in caps && login.password.any { it.code > 126 || it == '"' || it == '\\' }) {
                        run("AUTHENTICATE PLAIN", onContinue = { conn.writeLine(login.plain()) })
                    } else {
                        run(listOf("LOGIN ", Lit(login.user), " ", Lit(login.password)))
                    }
            }
        } catch (e: MailException) {
            throw MailException("Identifiants refusés par le serveur" + (e.message?.let { " ($it)" } ?: ""), auth = true, cause = e)
        }
        // Les capacités changent souvent après connexion.
        caps = emptySet()
        capability()
        if (has("ENABLE") && has("UTF8=ACCEPT")) runCatching { run("ENABLE UTF8=ACCEPT") }
    }

    fun list(): List<FolderInfo> = run("LIST \"\" \"*\"").filter { it.text.startsWith("* LIST") }.mapNotNull { u ->
        val v = u.values // LIST (flags) "/" name
        val flags = v.getOrNull(1)?.list?.mapNotNull { it.str?.lowercase() }?.toSet() ?: emptySet()
        val delim = v.getOrNull(2)?.str
        val raw = v.getOrNull(3)?.str ?: return@mapNotNull null
        FolderInfo(raw, ImapParse.decodeFolder(raw), delim, flags)
    }

    private fun mailbox(raw: String): Any = if (raw.all { it.code in 0x20..0x7E }) ImapParse.quote(raw) else Lit(raw)

    fun select(raw: String, readOnly: Boolean = false): Selected {
        var exists = 0
        var validity = 0L
        var next = 0L
        val res = run(listOf(if (readOnly) "EXAMINE " else "SELECT ", mailbox(raw)), status = { line ->
            ImapParse.code(line)?.let { (c, a) ->
                if (c == "UIDVALIDITY") validity = a.trim().toLongOrNull() ?: 0
                if (c == "UIDNEXT") next = a.trim().toLongOrNull() ?: 0
            }
        })
        for (u in res) {
            val t = u.text
            Regex("^\\* (\\d+) EXISTS").find(t)?.let { exists = it.groupValues[1].toInt() }
            ImapParse.code(t)?.let { (c, a) ->
                if (c == "UIDVALIDITY") validity = a.trim().toLongOrNull() ?: validity
                if (c == "UIDNEXT") next = a.trim().toLongOrNull() ?: next
            }
        }
        return Selected(exists, validity, next)
    }

    /** UID SEARCH ; les critères peuvent contenir des littéraux (texte non ASCII). */
    fun search(vararg criteria: Any): List<Long> {
        val parts = ArrayList<Any>()
        val utf8 = criteria.any { it is Lit && !it.s.all { c -> c.code < 128 } }
        parts += if (utf8 && !has("UTF8=ACCEPT")) "UID SEARCH CHARSET UTF-8 " else "UID SEARCH "
        criteria.forEachIndexed { i, c -> if (i > 0) parts += " "; parts += c }
        return run(parts).filter { it.text.startsWith("* SEARCH") }
            .flatMap { it.text.removePrefix("* SEARCH").trim().split(' ').mapNotNull { n -> n.toLongOrNull() } }
    }

    fun fetch(uids: String, items: String): List<Fetched> = run("UID FETCH $uids ($items)").mapNotNull { u ->
        val v = u.values // n FETCH (…)
        if (v.getOrNull(1)?.str?.uppercase() != "FETCH") return@mapNotNull null
        val map = ImapParse.fetchItems(v.getOrNull(2)?.list ?: return@mapNotNull null)
        val uid = map["UID"]?.str?.toLongOrNull() ?: return@mapNotNull null
        Fetched(uid, map)
    }

    fun store(uids: String, add: Boolean, flags: String) {
        run("UID STORE $uids ${if (add) "+" else "-"}FLAGS.SILENT ($flags)")
    }

    /** Déplace des messages : MOVE si possible, sinon COPY + suppression. */
    fun move(uids: String, dest: String) {
        if (has("MOVE")) { run(listOf("UID MOVE $uids ", mailbox(dest))); return }
        run(listOf("UID COPY $uids ", mailbox(dest)))
        delete(uids)
    }

    fun copy(uids: String, dest: String) { run(listOf("UID COPY $uids ", mailbox(dest))) }

    /** Supprime définitivement (\Deleted puis EXPUNGE, limité à ces messages si UIDPLUS). */
    fun delete(uids: String) {
        store(uids, true, "\\Deleted")
        if (has("UIDPLUS")) run("UID EXPUNGE $uids") else run("EXPUNGE")
    }

    /** Ajoute un message dans un dossier ; UID attribué si le serveur le dit (UIDPLUS). */
    fun append(folder: String, flags: String, message: ByteArray): Long? {
        var uid: Long? = null
        run(listOf("APPEND ", mailbox(folder), " ($flags) ", LitBytes(message)), status = { line ->
            ImapParse.code(line)?.takeIf { it.first == "APPENDUID" }?.let { uid = it.second.split(' ').getOrNull(1)?.toLongOrNull() }
        })
        return uid
    }

    fun create(name: String) { run(listOf("CREATE ", mailbox(ImapParse.encodeFolder(name)))) }

    fun noop() { run("NOOP") }

    fun logout() { runCatching { run("LOGOUT") } }

    override fun close() { logout(); conn.close() }

    /** Littéral texte ({n} + octets UTF-8). */
    class Lit(val s: String)
    class LitBytes(val b: ByteArray)

    private fun run(cmd: String, onContinue: (() -> Unit)? = null, status: ((String) -> Unit)? = null) = run(listOf(cmd), onContinue, status)

    /**
     * Envoie une commande (morceaux de texte et littéraux), lit les réponses jusqu'à la sienne.
     * NO ou BAD → MailException avec le texte du serveur.
     */
    private fun run(parts: List<Any>, onContinue: (() -> Unit)? = null, status: ((String) -> Unit)? = null): List<Untagged> {
        val t = "A" + (++tag)
        val out = ArrayList<Untagged>()
        val line = StringBuilder(t).append(' ')
        val literalPlus = has("LITERAL+")
        for (p in parts) {
            when (p) {
                is String -> line.append(p)
                is Lit, is LitBytes -> {
                    val bytes = if (p is Lit) p.s.toByteArray(Charsets.UTF_8) else (p as LitBytes).b
                    line.append('{').append(bytes.size).append(if (literalPlus) "+}" else "}")
                    conn.writeLine(line.toString())
                    line.setLength(0)
                    if (!literalPlus) {
                        // Attendre « + » (les réponses non étiquetées éventuelles sont gardées)
                        while (true) {
                            val r = readResponse()
                            if (r.isNotEmpty() && r[0] == '+'.code.toByte()) break
                            val s = String(r, Charsets.UTF_8)
                            if (s.startsWith("$t ")) throw MailException(s.substringAfter(' ').substringAfter(' ').trim())
                            if (s.startsWith("* ")) out += Untagged(r)
                        }
                    }
                    conn.write(bytes)
                }
            }
        }
        conn.writeLine(line.toString())
        while (true) {
            val r = readResponse()
            if (r.isEmpty()) continue
            when {
                r[0] == '*'.code.toByte() -> out += Untagged(r)
                r[0] == '+'.code.toByte() -> {
                    if (onContinue != null) onContinue()
                    // XOAUTH2 en échec : le serveur envoie une erreur en base64, on répond vide.
                    else conn.writeLine("")
                }
                else -> {
                    val s = String(r, Charsets.UTF_8)
                    if (!s.startsWith("$t ")) continue
                    val rest = s.substring(t.length + 1)
                    status?.invoke(rest)
                    if (rest.startsWith("OK", true)) return out
                    throw MailException(rest.substringAfter(' ').replace(Regex("^\\[[^]]*]\\s*"), "").trim().ifEmpty { rest })
                }
            }
        }
    }

    /** Une réponse complète : ligne, et littéraux « {n} » qui la prolongent. */
    private fun readResponse(): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = conn.readLineBytes()
            out.write(line)
            val m = Regex("\\{(\\d+)\\+?\\}$").find(String(line, Charsets.ISO_8859_1).takeLast(16)) ?: break
            out.write("\r\n".toByteArray())
            conn.readBytes(m.groupValues[1].toInt(), out)
        }
        return out.toByteArray()
    }

    companion object {
        /** « 1:5,8,10:12 » à partir d'une liste d'UID. */
        fun set(uids: Collection<Long>): String {
            if (uids.isEmpty()) return ""
            val s = uids.sorted()
            val sb = StringBuilder()
            var start = s[0]
            var prev = s[0]
            fun flush() { if (sb.isNotEmpty()) sb.append(','); sb.append(if (start == prev) "$start" else "$start:$prev") }
            for (u in s.drop(1)) {
                if (u == prev + 1) { prev = u; continue }
                flush(); start = u; prev = u
            }
            flush()
            return sb.toString()
        }
    }
}
