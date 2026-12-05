package fr.mail.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import fr.mail.mime.Address
import fr.mail.mime.Mime
import fr.mail.mime.Part
import fr.mail.net.Provider
import fr.mail.net.Security
import fr.mail.net.Servers
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Base SQLite : comptes, dossiers, messages (en-têtes, aperçu, structure ; les corps sont dans des
 * fichiers, voir [bodyFile]), actions à faire sur le serveur, brouillons et boîte d'envoi.
 */
class Db(private val ctx: Context) : SQLiteOpenHelper(ctx, "mail.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(false) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE accounts(id INTEGER PRIMARY KEY, email TEXT NOT NULL, name TEXT NOT NULL DEFAULT '',
            imap_host TEXT, imap_port INTEGER, imap_sec TEXT, smtp_host TEXT, smtp_port INTEGER, smtp_sec TEXT, user TEXT,
            provider TEXT, saves_sent INTEGER DEFAULT 0, auth TEXT, secret TEXT, position INTEGER DEFAULT 0)""",
        )
        db.execSQL(
            """CREATE TABLE folders(id INTEGER PRIMARY KEY, account_id INTEGER NOT NULL, raw TEXT NOT NULL, name TEXT NOT NULL,
            role TEXT NOT NULL, delim TEXT, uid_validity INTEGER DEFAULT 0, uid_next INTEGER DEFAULT 0, synced_at INTEGER DEFAULT 0,
            notified_uid INTEGER DEFAULT 0, UNIQUE(account_id, raw))""",
        )
        db.execSQL(
            """CREATE TABLE messages(id INTEGER PRIMARY KEY, account_id INTEGER NOT NULL, folder_id INTEGER NOT NULL, uid INTEGER NOT NULL,
            msgid TEXT NOT NULL DEFAULT '', in_reply_to TEXT, refs TEXT NOT NULL DEFAULT '', thread INTEGER NOT NULL DEFAULT 0,
            subject TEXT NOT NULL DEFAULT '', from_name TEXT NOT NULL DEFAULT '', from_addr TEXT NOT NULL DEFAULT '', sender TEXT NOT NULL DEFAULT '',
            to_list TEXT, cc_list TEXT, reply_to TEXT, date INTEGER NOT NULL, seen INTEGER DEFAULT 0, flagged INTEGER DEFAULT 0,
            answered INTEGER DEFAULT 0, size INTEGER DEFAULT 0, preview TEXT NOT NULL DEFAULT '', has_att INTEGER DEFAULT 0, parts TEXT,
            text_part TEXT, html_part TEXT, loaded INTEGER DEFAULT 0, unsub TEXT, UNIQUE(folder_id, uid))""",
        )
        db.execSQL("CREATE INDEX m_thread ON messages(thread)")
        db.execSQL("CREATE INDEX m_msgid ON messages(account_id, msgid)")
        db.execSQL("CREATE INDEX m_folder_date ON messages(folder_id, date)")
        db.execSQL(
            """CREATE TABLE ops(id INTEGER PRIMARY KEY, account_id INTEGER NOT NULL, kind TEXT NOT NULL, folder_id INTEGER, uids TEXT,
            dest_id INTEGER, flag TEXT, value INTEGER, msg_ids TEXT, draft_id INTEGER, due INTEGER DEFAULT 0, created INTEGER)""",
        )
        db.execSQL(
            """CREATE TABLE drafts(id INTEGER PRIMARY KEY, account_id INTEGER NOT NULL, to_list TEXT, cc_list TEXT, bcc_list TEXT,
            subject TEXT, body TEXT, in_reply_to TEXT, refs TEXT, reply_msg INTEGER DEFAULT 0, files TEXT, server_folder INTEGER DEFAULT 0,
            server_uid INTEGER DEFAULT 0, uploaded INTEGER DEFAULT 0, updated INTEGER)""",
        )
        db.execSQL(
            """CREATE TABLE outbox(id INTEGER PRIMARY KEY, draft_id INTEGER NOT NULL, account_id INTEGER NOT NULL, send_at INTEGER NOT NULL,
            state TEXT NOT NULL, error TEXT, attempts INTEGER DEFAULT 0)""",
        )
        db.execSQL("CREATE TABLE images(addr TEXT PRIMARY KEY)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private val w get() = writableDatabase
    private val r get() = readableDatabase

    private fun <T> Cursor.map(f: (Cursor) -> T): List<T> = use { c -> buildList { while (c.moveToNext()) add(f(c)) } }
    private fun Cursor.str(n: String): String = getString(getColumnIndexOrThrow(n)) ?: ""
    private fun Cursor.strOrNull(n: String): String? = getString(getColumnIndexOrThrow(n))
    private fun Cursor.long(n: String): Long = getLong(getColumnIndexOrThrow(n))
    private fun Cursor.int(n: String): Int = getInt(getColumnIndexOrThrow(n))
    private fun Cursor.bool(n: String): Boolean = getInt(getColumnIndexOrThrow(n)) != 0

    // ——— Comptes ———

    private fun account(c: Cursor) = Account(
        id = c.long("id"), email = c.str("email"), name = c.str("name"),
        servers = Servers(
            c.str("imap_host"), c.int("imap_port"), Security.valueOf(c.str("imap_sec")),
            c.str("smtp_host"), c.int("smtp_port"), Security.valueOf(c.str("smtp_sec")),
            c.str("user"), runCatching { Provider.valueOf(c.str("provider")) }.getOrDefault(Provider.NONE), c.bool("saves_sent"),
        ),
        auth = runCatching { AuthKind.valueOf(c.str("auth")) }.getOrDefault(AuthKind.PASSWORD),
        secret = c.str("secret"), position = c.int("position"),
    )

    fun accounts(): List<Account> = r.rawQuery("SELECT * FROM accounts ORDER BY position, id", null).map { account(it) }

    fun account(id: Long): Account? = r.rawQuery("SELECT * FROM accounts WHERE id=?", arrayOf("$id")).map { account(it) }.firstOrNull()

    fun saveAccount(a: Account): Long {
        val v = ContentValues().apply {
            put("email", a.email); put("name", a.name)
            put("imap_host", a.servers.imapHost); put("imap_port", a.servers.imapPort); put("imap_sec", a.servers.imapSec.name)
            put("smtp_host", a.servers.smtpHost); put("smtp_port", a.servers.smtpPort); put("smtp_sec", a.servers.smtpSec.name)
            put("user", a.servers.user); put("provider", a.servers.provider.name); put("saves_sent", if (a.servers.savesSent) 1 else 0)
            put("auth", a.auth.name); put("secret", a.secret); put("position", a.position)
        }
        return if (a.id == 0L) w.insert("accounts", null, v) else { w.update("accounts", v, "id=?", arrayOf("${a.id}")); a.id }
    }

    fun deleteAccount(id: Long) {
        val ids = r.rawQuery("SELECT id FROM messages WHERE account_id=?", arrayOf("$id")).map { it.getLong(0) }
        w.beginTransaction()
        try {
            for (t in listOf("folders", "messages", "ops", "drafts", "outbox")) w.delete(t, "account_id=?", arrayOf("$id"))
            w.delete("accounts", "id=?", arrayOf("$id"))
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        ids.forEach { deleteBody(it) }
    }

    // ——— Dossiers ———

    private fun folder(c: Cursor) = Folder(
        c.long("id"), c.long("account_id"), c.str("raw"), c.str("name"), runCatching { Role.valueOf(c.str("role")) }.getOrDefault(Role.OTHER),
        c.strOrNull("delim"), c.long("uid_validity"), c.long("uid_next"), c.long("synced_at"),
        c.getColumnIndex("unread").takeIf { it >= 0 }?.let { c.getInt(it) } ?: 0, c.long("notified_uid"),
    )

    private val folderCols = "f.*, (SELECT COUNT(*) FROM messages m WHERE m.folder_id=f.id AND m.seen=0) AS unread"

    fun folders(accountId: Long): List<Folder> =
        r.rawQuery("SELECT $folderCols FROM folders f WHERE account_id=?", arrayOf("$accountId")).map { folder(it) }
            .sortedWith(compareBy<Folder>({ Role.ORDER.indexOf(it.role) }, { it.name.lowercase() }))

    fun allFolders(): List<Folder> = r.rawQuery("SELECT $folderCols FROM folders f", null).map { folder(it) }

    fun folder(id: Long): Folder? = r.rawQuery("SELECT $folderCols FROM folders f WHERE id=?", arrayOf("$id")).map { folder(it) }.firstOrNull()

    fun folderByRole(accountId: Long, role: Role): Folder? = folders(accountId).firstOrNull { it.role == role }

    /** Liste des dossiers du serveur : ajoute les nouveaux, met à jour les rôles, retire ceux qui ont disparu. */
    fun syncFolders(accountId: Long, list: List<Triple<String, String, Pair<Role, String?>>>) {
        val existing = r.rawQuery("SELECT id, raw FROM folders WHERE account_id=?", arrayOf("$accountId")).map { it.getString(1) to it.getLong(0) }.toMap()
        val seen = HashSet<String>()
        w.beginTransaction()
        try {
            for ((raw, name, rd) in list) {
                seen += raw
                val v = ContentValues().apply { put("account_id", accountId); put("raw", raw); put("name", name); put("role", rd.first.name); put("delim", rd.second) }
                val id = existing[raw]
                if (id == null) w.insert("folders", null, v) else w.update("folders", v, "id=?", arrayOf("$id"))
            }
            for ((raw, id) in existing) if (raw !in seen) {
                w.delete("folders", "id=?", arrayOf("$id"))
                w.delete("messages", "folder_id=?", arrayOf("$id"))
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
    }

    fun setFolderState(id: Long, uidValidity: Long, uidNext: Long, syncedAt: Long) {
        w.update("folders", ContentValues().apply { put("uid_validity", uidValidity); put("uid_next", uidNext); put("synced_at", syncedAt) }, "id=?", arrayOf("$id"))
    }

    fun setNotified(id: Long, uid: Long) { w.execSQL("UPDATE folders SET notified_uid=MAX(notified_uid, ?) WHERE id=?", arrayOf(uid, id)) }

    /** Plus haut UID connu d'un dossier. */
    fun maxUid(folderId: Long): Long = r.rawQuery("SELECT MAX(uid) FROM messages WHERE folder_id=?", arrayOf("$folderId")).use { if (it.moveToFirst()) it.getLong(0) else 0 }

    // ——— Messages ———

    /** UID → (id, vu, suivi, répondu) des messages d'un dossier. */
    fun uids(folderId: Long): Map<Long, LongArray> =
        r.rawQuery("SELECT uid, id, seen, flagged, answered FROM messages WHERE folder_id=? AND uid>0", arrayOf("$folderId"))
            .map { it.getLong(0) to longArrayOf(it.getLong(1), it.getLong(2), it.getLong(3), it.getLong(4)) }.toMap()

    fun wipeFolder(folderId: Long) {
        val ids = r.rawQuery("SELECT id FROM messages WHERE folder_id=?", arrayOf("$folderId")).map { it.getLong(0) }
        w.delete("messages", "folder_id=?", arrayOf("$folderId"))
        ids.forEach { deleteBody(it) }
    }

    /** En-têtes d'un nouveau message ; le rattache à son fil (References, In-Reply-To). */
    class NewMsg(
        val accountId: Long, val folderId: Long, val uid: Long, val messageId: String, val inReplyTo: String?, val references: List<String>,
        val subject: String, val from: Address?, val to: List<Address>, val cc: List<Address>, val replyTo: List<Address>,
        val date: Long, val seen: Boolean, val flagged: Boolean, val answered: Boolean, val size: Long,
        val parts: List<Part>, val textPart: String?, val htmlPart: String?, val hasAttachments: Boolean, val unsubscribe: String?,
    )

    fun insert(m: NewMsg): Long {
        val db = w
        db.beginTransaction()
        try {
            // Message déplacé ici par l'app, qui arrive maintenant du serveur avec son vrai UID.
            if (m.messageId.isNotEmpty()) {
                val local = db.rawQuery("SELECT id FROM messages WHERE folder_id=? AND uid<0 AND msgid=? LIMIT 1", arrayOf("${m.folderId}", m.messageId))
                    .map { it.getLong(0) }.firstOrNull()
                if (local != null) {
                    db.execSQL("UPDATE messages SET uid=?, seen=?, flagged=?, answered=? WHERE id=?",
                        arrayOf(m.uid, if (m.seen) 1 else 0, if (m.flagged) 1 else 0, if (m.answered) 1 else 0, local))
                    db.setTransactionSuccessful()
                    return local
                }
            }
            val refs = (m.references + listOfNotNull(m.inReplyTo)).distinct()
            val v = ContentValues().apply {
                put("account_id", m.accountId); put("folder_id", m.folderId); put("uid", m.uid); put("msgid", m.messageId)
                put("in_reply_to", m.inReplyTo); put("refs", refs.joinToString(" ") { "<$it>" }); put("subject", m.subject)
                put("from_name", m.from?.name.orEmpty()); put("from_addr", m.from?.email.orEmpty())
                put("sender", (m.from?.display ?: "").replace(',', ' '))
                put("to_list", addrs(m.to)); put("cc_list", addrs(m.cc)); put("reply_to", addrs(m.replyTo))
                put("date", m.date); put("seen", if (m.seen) 1 else 0); put("flagged", if (m.flagged) 1 else 0); put("answered", if (m.answered) 1 else 0)
                put("size", m.size); put("has_att", if (m.hasAttachments) 1 else 0); put("parts", Part.json(m.parts))
                put("text_part", m.textPart); put("html_part", m.htmlPart); put("unsub", m.unsubscribe)
            }
            val id = db.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE)
            if (id <= 0) { db.setTransactionSuccessful(); return -1 }
            // Fils : messages cités par celui-ci, ou qui le citent, ou copies du même message.
            val threads = HashSet<Long>()
            val ids = (refs + m.messageId).filter { it.isNotEmpty() }
            for (chunk in ids.chunked(50)) {
                val q = chunk.joinToString(",") { "?" }
                db.rawQuery("SELECT DISTINCT thread FROM messages WHERE account_id=? AND id<>? AND msgid IN ($q)",
                    arrayOf("${m.accountId}", "$id") + chunk.toTypedArray()).map { it.getLong(0) }.forEach { threads += it }
            }
            if (m.messageId.isNotEmpty()) {
                db.rawQuery("SELECT DISTINCT thread FROM messages WHERE account_id=? AND id<>? AND refs LIKE ?",
                    arrayOf("${m.accountId}", "$id", "%<${m.messageId.replace("%", "").replace("_", "")}>%")).map { it.getLong(0) }.forEach { threads += it }
            }
            threads.remove(0)
            val thread = threads.minOrNull() ?: id
            db.execSQL("UPDATE messages SET thread=? WHERE id=?", arrayOf(thread, id))
            if (threads.size > 1) {
                val others = threads.filter { it != thread }
                db.execSQL("UPDATE messages SET thread=? WHERE thread IN (${others.joinToString(",")})", arrayOf(thread))
            }
            db.setTransactionSuccessful()
            return id
        } finally { db.endTransaction() }
    }

    private fun addrs(l: List<Address>) = JSONArray().apply { l.forEach { put(JSONObject().put("n", it.name).put("e", it.email)) } }.toString()

    private fun addrs(s: String?): List<Address> = runCatching {
        val a = JSONArray(s ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Address(o.optString("n"), o.optString("e")) } }
    }.getOrDefault(emptyList())

    private fun msg(c: Cursor) = Msg(
        id = c.long("id"), accountId = c.long("account_id"), folderId = c.long("folder_id"), uid = c.long("uid"),
        messageId = c.str("msgid"), inReplyTo = c.strOrNull("in_reply_to"), references = Mime.ids(c.str("refs")), thread = c.long("thread"),
        subject = c.str("subject"), from = c.str("from_addr").takeIf { it.isNotEmpty() || c.str("from_name").isNotEmpty() }?.let { Address(c.str("from_name"), it) },
        to = addrs(c.strOrNull("to_list")), cc = addrs(c.strOrNull("cc_list")), replyTo = addrs(c.strOrNull("reply_to")),
        date = c.long("date"), seen = c.bool("seen"), flagged = c.bool("flagged"), answered = c.bool("answered"), size = c.long("size"),
        preview = c.str("preview"), hasAttachments = c.bool("has_att"), parts = Part.list(c.strOrNull("parts")),
        textPart = c.strOrNull("text_part"), htmlPart = c.strOrNull("html_part"), loaded = c.bool("loaded"), unsubscribe = c.strOrNull("unsub"),
    )

    fun message(id: Long): Msg? = r.rawQuery("SELECT * FROM messages WHERE id=?", arrayOf("$id")).map { msg(it) }.firstOrNull()

    fun messages(ids: Collection<Long>): List<Msg> = if (ids.isEmpty()) emptyList()
    else r.rawQuery("SELECT * FROM messages WHERE id IN (${ids.joinToString(",")})", null).map { msg(it) }

    /** Messages d'un fil, du plus ancien au plus récent ; une copie par message (Gmail range un message dans plusieurs dossiers). */
    fun thread(thread: Long, hideFolders: Set<Long>): List<Msg> {
        val all = r.rawQuery("SELECT * FROM messages WHERE thread=? ORDER BY date, id", arrayOf("$thread")).map { msg(it) }
        val visible = all.filter { it.folderId !in hideFolders }.ifEmpty { all }
        return visible.groupBy { it.messageId.ifEmpty { "#${it.id}" } }.values.map { copies -> copies.maxByOrNull { if (it.loaded) 1 else 0 }!! }
            .sortedBy { it.date }
    }

    /** Messages d'un fil présents dans ces dossiers (actions sur une ligne de la liste). */
    fun threadIn(thread: Long, folderIds: Collection<Long>): List<Msg> =
        r.rawQuery("SELECT * FROM messages WHERE thread=? AND folder_id IN (${folderIds.joinToString(",")})", arrayOf("$thread")).map { msg(it) }

    /**
     * Fils de ces dossiers, du plus récent au plus ancien. [query] : recherche dans l'objet, les
     * expéditeurs, l'aperçu. [flaggedOnly] : seulement les fils suivis.
     */
    fun threads(folderIds: Collection<Long>, limit: Int, query: String? = null, flaggedOnly: Boolean = false, bodyHits: Set<Long> = emptySet()): List<ThreadRow> {
        if (folderIds.isEmpty()) return emptyList()
        val args = ArrayList<String>()
        val where = StringBuilder("m.folder_id IN (${folderIds.joinToString(",")})")
        if (flaggedOnly) where.append(" AND m.thread IN (SELECT thread FROM messages WHERE flagged=1)")
        if (!query.isNullOrBlank()) {
            val like = "%" + query.trim().replace("%", "").replace("_", "") + "%"
            where.append(" AND m.thread IN (SELECT thread FROM messages WHERE subject LIKE ? OR sender LIKE ? OR from_addr LIKE ? OR to_list LIKE ? OR preview LIKE ?")
            repeat(5) { args += like }
            if (bodyHits.isNotEmpty()) where.append(" OR id IN (${bodyHits.joinToString(",")})")
            where.append(")")
        }
        val sql = """SELECT m.thread, MAX(m.date) AS d, m.id, m.account_id, m.folder_id, m.subject, m.preview, m.from_addr,
            COUNT(*) AS n, SUM(m.seen=0) AS unread, SUM(m.flagged) AS fl, SUM(m.has_att) AS att, -- un seul MAX : les colonnes nues viennent de la ligne la plus récente
           
            GROUP_CONCAT(DISTINCT CASE WHEN lower(m.from_addr)=lower(a.email) THEN 'moi' ELSE m.sender END) AS senders
            FROM messages m JOIN accounts a ON a.id=m.account_id WHERE $where GROUP BY m.thread ORDER BY d DESC LIMIT $limit"""
        return r.rawQuery(sql, args.toTypedArray()).map { c ->
            ThreadRow(
                thread = c.getLong(0), latestId = c.getLong(2), accountId = c.getLong(3), folderId = c.getLong(4), subject = c.getString(5) ?: "",
                senders = c.getString(12) ?: "", preview = c.getString(6) ?: "", date = c.getLong(1), count = c.getInt(8), unread = c.getInt(9),
                flagged = c.getInt(10) != 0, hasAttachments = c.getInt(11) != 0, fromAddr = c.getString(7) ?: "",
            )
        }
    }

    fun setLoaded(id: Long, preview: String) {
        w.update("messages", ContentValues().apply { put("loaded", 1); put("preview", preview) }, "id=?", arrayOf("$id"))
    }

    fun setPreview(id: Long, preview: String) { w.update("messages", ContentValues().apply { put("preview", preview) }, "id=?", arrayOf("$id")) }

    fun setStructure(id: Long, parts: List<Part>, text: String?, html: String?, hasAtt: Boolean) {
        w.update("messages", ContentValues().apply { put("parts", Part.json(parts)); put("text_part", text); put("html_part", html); put("has_att", if (hasAtt) 1 else 0) }, "id=?", arrayOf("$id"))
    }

    /** Messages récents d'un dossier dont le corps n'est pas encore sur le téléphone. */
    fun notLoaded(folderId: Long, since: Long, maxSize: Long, limit: Int): List<Msg> =
        r.rawQuery("SELECT * FROM messages WHERE folder_id=? AND loaded=0 AND uid>0 AND date>=? AND size<=? ORDER BY date DESC LIMIT $limit",
            arrayOf("$folderId", "$since", "$maxSize")).map { msg(it) }

    fun setFlags(id: Long, seen: Boolean? = null, flagged: Boolean? = null, answered: Boolean? = null) {
        val v = ContentValues()
        seen?.let { v.put("seen", if (it) 1 else 0) }
        flagged?.let { v.put("flagged", if (it) 1 else 0) }
        answered?.let { v.put("answered", if (it) 1 else 0) }
        if (v.size() > 0) w.update("messages", v, "id=?", arrayOf("$id"))
    }

    /** Déplacement fait d'avance sur le téléphone (UID provisoire négatif jusqu'à la relève). */
    fun moveLocal(id: Long, folderId: Long) { w.execSQL("UPDATE OR IGNORE messages SET folder_id=?, uid=-id WHERE id=?", arrayOf(folderId, id)) }

    /** Annule un déplacement local. */
    fun restoreLocal(id: Long, folderId: Long, uid: Long) { w.execSQL("UPDATE OR IGNORE messages SET folder_id=?, uid=? WHERE id=?", arrayOf(folderId, uid, id)) }

    fun deleteMessages(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.chunked(500)) w.execSQL("DELETE FROM messages WHERE id IN (${chunk.joinToString(",")})")
        ids.forEach { deleteBody(it) }
    }

    /** Messages provisoires (UID négatif) d'un dossier : ceux dont le déplacement n'a pas abouti. */
    fun provisional(folderId: Long): List<Long> = r.rawQuery("SELECT id FROM messages WHERE folder_id=? AND uid<0", arrayOf("$folderId")).map { it.getLong(0) }

    /** Correspondants connus (expéditeurs), les plus récents d'abord, pour les suggestions. */
    fun knownAddresses(limit: Int = 500): List<Address> =
        r.rawQuery("SELECT from_name, from_addr, MAX(date) AS d FROM messages WHERE from_addr<>'' GROUP BY lower(from_addr) ORDER BY d DESC LIMIT $limit", null)
            .map { Address(it.getString(0) ?: "", it.getString(1)) }

    fun unreadInboxes(): Int = r.rawQuery(
        "SELECT COUNT(*) FROM messages m JOIN folders f ON f.id=m.folder_id WHERE f.role='INBOX' AND m.seen=0", null,
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // Corps des messages : fichiers, pas de limite de taille de curseur.
    fun bodyFile(id: Long, html: Boolean) = File(File(ctx.filesDir, "bodies").apply { mkdirs() }, "$id." + if (html) "html" else "txt")

    private fun deleteBody(id: Long) {
        bodyFile(id, false).delete(); bodyFile(id, true).delete()
        File(ctx.cacheDir, "att/$id").deleteRecursively()
    }

    // ——— Images distantes autorisées par expéditeur ———

    fun imagesAllowed(addr: String): Boolean =
        r.rawQuery("SELECT 1 FROM images WHERE addr=?", arrayOf(addr.lowercase())).use { it.moveToFirst() }

    fun allowImages(addr: String) {
        w.insertWithOnConflict("images", null, ContentValues().apply { put("addr", addr.lowercase()) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    // ——— Actions à faire sur le serveur ———

    enum class OpKind { FLAG, MOVE, DELETE, SAVE_DRAFT, DELETE_DRAFT }

    data class Op(
        val id: Long, val accountId: Long, val kind: OpKind, val folderId: Long, val uids: List<Long>, val destId: Long,
        val flag: String?, val value: Boolean, val msgIds: List<Long>, val draftId: Long, val due: Long,
    )

    fun addOp(accountId: Long, kind: OpKind, folderId: Long = 0, uids: List<Long> = emptyList(), destId: Long = 0, flag: String? = null,
              value: Boolean = true, msgIds: List<Long> = emptyList(), draftId: Long = 0, due: Long = 0): Long =
        w.insert("ops", null, ContentValues().apply {
            put("account_id", accountId); put("kind", kind.name); put("folder_id", folderId); put("uids", uids.joinToString(","))
            put("dest_id", destId); put("flag", flag); put("value", if (value) 1 else 0); put("msg_ids", msgIds.joinToString(","))
            put("draft_id", draftId); put("due", due); put("created", System.currentTimeMillis())
        })

    fun ops(accountId: Long, now: Long): List<Op> = r.rawQuery("SELECT * FROM ops WHERE account_id=? AND due<=? ORDER BY id", arrayOf("$accountId", "$now")).map { c ->
        Op(c.long("id"), c.long("account_id"), OpKind.valueOf(c.str("kind")), c.long("folder_id"),
            c.str("uids").split(',').mapNotNull { it.toLongOrNull() }, c.long("dest_id"), c.strOrNull("flag"), c.bool("value"),
            c.str("msg_ids").split(',').mapNotNull { it.toLongOrNull() }, c.long("draft_id"), c.long("due"))
    }

    fun hasOps(): Boolean = r.rawQuery("SELECT 1 FROM ops LIMIT 1", null).use { it.moveToFirst() }

    fun nextOpDue(): Long? = r.rawQuery("SELECT MIN(due) FROM ops", null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    fun deleteOp(id: Long) { w.delete("ops", "id=?", arrayOf("$id")) }

    /** UID d'un dossier visés par une action en attente : la relève ne doit pas les remettre. */
    fun pendingUids(folderId: Long): Set<Long> =
        r.rawQuery("SELECT uids FROM ops WHERE folder_id=?", arrayOf("$folderId")).map { it.getString(0) ?: "" }
            .flatMap { s -> s.split(',').mapNotNull { it.toLongOrNull() } }.toSet()

    // ——— Brouillons ———

    private fun files(json: String?): List<DraftFile> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it).let { o -> DraftFile(o.getString("n"), o.getString("t"), o.getString("p"), o.optLong("s")) } }
    }.getOrDefault(emptyList())

    private fun draft(c: Cursor) = Draft(
        c.long("id"), c.long("account_id"), c.str("to_list"), c.str("cc_list"), c.str("bcc_list"), c.str("subject"), c.str("body"),
        c.strOrNull("in_reply_to"), Mime.ids(c.str("refs")), c.long("reply_msg"), files(c.strOrNull("files")),
        c.long("server_folder"), c.long("server_uid"), c.long("updated"), c.bool("uploaded"),
    )

    fun draft(id: Long): Draft? = r.rawQuery("SELECT * FROM drafts WHERE id=?", arrayOf("$id")).map { draft(it) }.firstOrNull()

    /** Brouillons pas encore copiés sur le serveur, et hors boîte d'envoi. */
    fun localDrafts(accountIds: Collection<Long>): List<Draft> = if (accountIds.isEmpty()) emptyList() else
        r.rawQuery("SELECT * FROM drafts WHERE account_id IN (${accountIds.joinToString(",")}) AND server_uid=0 AND id NOT IN (SELECT draft_id FROM outbox) ORDER BY updated DESC", null)
            .map { draft(it) }

    /** Brouillon local correspondant à une copie sur le serveur. */
    fun draftForServer(folderId: Long, uid: Long): Draft? =
        r.rawQuery("SELECT * FROM drafts WHERE server_folder=? AND server_uid=?", arrayOf("$folderId", "$uid")).map { draft(it) }.firstOrNull()

    fun saveDraft(d: Draft): Long {
        val v = ContentValues().apply {
            put("account_id", d.accountId); put("to_list", d.to); put("cc_list", d.cc); put("bcc_list", d.bcc); put("subject", d.subject)
            put("body", d.body); put("in_reply_to", d.inReplyTo); put("refs", d.references.joinToString(" ") { "<$it>" }); put("reply_msg", d.replyMsg)
            put("files", JSONArray().apply { d.files.forEach { put(JSONObject().put("n", it.name).put("t", it.type).put("p", it.path).put("s", it.size)) } }.toString())
            put("server_folder", d.serverFolder); put("server_uid", d.serverUid); put("uploaded", if (d.uploaded) 1 else 0)
            put("updated", System.currentTimeMillis())
        }
        return if (d.id == 0L) w.insert("drafts", null, v) else { w.update("drafts", v, "id=?", arrayOf("${d.id}")); d.id }
    }

    fun setDraftServer(id: Long, folderId: Long, uid: Long) {
        w.update("drafts", ContentValues().apply { put("server_folder", folderId); put("server_uid", uid); put("uploaded", 1) }, "id=?", arrayOf("$id"))
    }

    fun deleteDraft(id: Long) {
        draft(id)?.files?.forEach { File(it.path).delete() }
        File(ctx.filesDir, "drafts/$id").deleteRecursively()
        w.delete("drafts", "id=?", arrayOf("$id"))
    }

    // ——— Boîte d'envoi ———

    private fun outbox(c: Cursor) = Outbox(
        c.long("id"), c.long("draft_id"), c.long("account_id"), c.long("send_at"), OutState.valueOf(c.str("state")), c.strOrNull("error"),
        c.int("attempts"), c.str("subject"), c.str("to_list"),
    )

    private val outCols = "o.*, d.subject AS subject, d.to_list AS to_list"

    fun outbox(): List<Outbox> = r.rawQuery("SELECT $outCols FROM outbox o JOIN drafts d ON d.id=o.draft_id ORDER BY send_at", null).map { outbox(it) }

    fun outboxItem(id: Long): Outbox? = r.rawQuery("SELECT $outCols FROM outbox o JOIN drafts d ON d.id=o.draft_id WHERE o.id=?", arrayOf("$id")).map { outbox(it) }.firstOrNull()

    fun outboxForDraft(draftId: Long): Outbox? = r.rawQuery("SELECT $outCols FROM outbox o JOIN drafts d ON d.id=o.draft_id WHERE o.draft_id=?", arrayOf("$draftId")).map { outbox(it) }.firstOrNull()

    fun queue(draftId: Long, accountId: Long, sendAt: Long): Long {
        w.delete("outbox", "draft_id=?", arrayOf("$draftId"))
        return w.insert("outbox", null, ContentValues().apply {
            put("draft_id", draftId); put("account_id", accountId); put("send_at", sendAt); put("state", OutState.QUEUED.name)
        })
    }

    fun setOutState(id: Long, state: OutState, error: String? = null, attemptsInc: Boolean = false) {
        w.execSQL("UPDATE outbox SET state=?, error=?, attempts=attempts+? WHERE id=?", arrayOf(state.name, error, if (attemptsInc) 1 else 0, id))
    }

    fun unqueue(id: Long) { w.delete("outbox", "id=?", arrayOf("$id")) }
}
