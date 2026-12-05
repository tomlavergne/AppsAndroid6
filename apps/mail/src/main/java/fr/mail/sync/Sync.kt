package fr.mail.sync

import fr.mail.App
import fr.mail.data.Account
import fr.mail.data.Db
import fr.mail.data.Folder
import fr.mail.data.Msg
import fr.mail.data.Role
import fr.mail.data.Roles
import fr.mail.mime.Codec
import fr.mail.mime.Layout
import fr.mail.mime.Mime
import fr.mail.mime.MimeParser
import fr.mail.mime.Node
import fr.mail.mime.Part
import fr.mail.mime.Text
import fr.mail.mime.header
import fr.mail.net.Fetched
import fr.mail.net.Imap
import fr.mail.net.ImapParse
import fr.mail.net.V
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Relève : dossiers, nouveaux messages, drapeaux, suppressions ; corps et pièces jointes à la demande. */
object Sync {
    private val db: Db get() = App.instance.db

    private const val HEADERS = "BODY.PEEK[HEADER.FIELDS (FROM TO CC REPLY-TO SUBJECT DATE MESSAGE-ID IN-REPLY-TO REFERENCES LIST-UNSUBSCRIBE)]"
    private const val ITEMS = "UID FLAGS INTERNALDATE RFC822.SIZE BODYSTRUCTURE $HEADERS"
    private const val DAY = 86_400_000L

    /** Dossiers relevés à chaque fois (les autres quand on les ouvre). */
    val AUTO = setOf(Role.INBOX, Role.SENT, Role.DRAFTS)

    /**
     * Relève un compte : actions en attente, liste des dossiers (une fois par jour), dossiers [roles] et
     * [extra]. Renvoie les nouveaux messages non lus des boîtes de réception, à notifier.
     */
    suspend fun account(a: Account, roles: Set<Role> = AUTO, extra: Collection<Long> = emptyList()): List<Msg> =
        Session.lock(a.id).withLock {
            Session.imap(db, a).use { imap ->
                Ops.run(imap, a)
                var folders = db.folders(a.id)
                if (folders.isEmpty() || folders.all { System.currentTimeMillis() - it.syncedAt > DAY } || folders.none { it.role == Role.INBOX }) {
                    listFolders(imap, a)
                    folders = db.folders(a.id)
                }
                val fresh = ArrayList<Msg>()
                for (f in folders.filter { it.role in roles || it.id in extra }) {
                    fresh += folder(imap, f)
                }
                App.instance.touch()
                // Corps des messages récents : lisibles sans réseau
                val since = System.currentTimeMillis() - App.instance.prefs.offlineDays * DAY
                for (f in folders.filter { it.role in roles || it.id in extra }) {
                    var n = 0
                    for (m in db.notLoaded(f.id, since, 2_000_000, 60)) {
                        if (runCatching { load(imap, f, m) }.isSuccess) n++
                        if (n % 10 == 0) App.instance.touch()
                    }
                }
                App.instance.touch()
                fresh
            }
        }

    fun listFolders(imap: Imap, a: Account) {
        val list = imap.list().filter { it.selectable }
        val roles = Roles.assign(list.map { Triple(it.name, it.flags, it.delimiter) })
        db.syncFolders(a.id, list.mapIndexed { i, f -> Triple(f.raw, f.name, roles[i] to f.delimiter) })
    }

    /** Relève un dossier ; renvoie les nouveaux messages non lus d'une boîte de réception jamais notifiés. */
    fun folder(imap: Imap, f0: Folder): List<Msg> {
        var f = f0
        val sel = imap.select(f.raw)
        if (f.uidValidity != 0L && sel.uidValidity != f.uidValidity) {
            // Le serveur a renuméroté le dossier : on repart de zéro.
            db.wipeFolder(f.id)
            f = f.copy(uidNext = 0, notifiedUid = 0)
        }
        val firstTime = f.uidNext == 0L
        val local = db.uids(f.id)
        val pending = db.pendingUids(f.id)
        val maxUid = local.keys.maxOrNull() ?: 0L
        val inserted = ArrayList<Long>()

        // Nouveaux messages
        if (sel.exists > 0) {
            val newUids: List<Long> = if (maxUid == 0L) {
                val since = imap.search("SINCE", imapDate(System.currentTimeMillis() - 30 * DAY))
                val base = if (since.size >= 50) since else (imap.search("ALL").takeLast(50) + since).distinct()
                base.sorted().takeLast(300)
            } else emptyList()
            val ranges = if (maxUid == 0L) newUids.chunked(50).map { Imap.set(it) } else listOf("${maxUid + 1}:*")
            for (r in ranges) {
                if (r.isEmpty()) continue
                for (fe in imap.fetch(r, ITEMS)) {
                    if (fe.uid <= maxUid || fe.uid in local || fe.uid in pending) continue
                    val id = insert(f, fe)
                    if (id > 0) inserted += id
                }
            }
        }

        // Drapeaux et suppressions des messages déjà connus
        if (local.isNotEmpty()) {
            val known = local.keys
            val onServer = HashSet<Long>()
            for (fe in imap.fetch("${known.min()}:${known.max()}", "UID FLAGS")) {
                onServer += fe.uid
                val l = local[fe.uid] ?: continue
                if (fe.uid in pending) continue
                val flags = flags(fe)
                val seen = "\\seen" in flags
                val flagged = "\\flagged" in flags
                val answered = "\\answered" in flags
                if (seen != (l[1] == 1L) || flagged != (l[2] == 1L) || answered != (l[3] == 1L)) db.setFlags(l[0], seen, flagged, answered)
            }
            val gone = known.filter { it !in onServer && it !in pending }.mapNotNull { local[it]?.get(0) }
            db.deleteMessages(gone)
        }
        // Déplacements locaux jamais arrivés (plus d'action en attente) : on les retire.
        if (db.pendingUids(f.id).isEmpty() && !db.hasOps()) db.deleteMessages(db.provisional(f.id))

        db.setFolderState(f.id, sel.uidValidity, sel.uidNext, System.currentTimeMillis())
        if (f.role != Role.INBOX || inserted.isEmpty()) return emptyList()
        val msgs = db.messages(inserted)
        val top = msgs.maxOfOrNull { it.uid } ?: 0
        if (firstTime || f.notifiedUid == 0L) { db.setNotified(f.id, top); return emptyList() }
        val out = msgs.filter { !it.seen && it.uid > f.notifiedUid }
        db.setNotified(f.id, top)
        return out
    }

    private fun flags(fe: Fetched) = fe.items["FLAGS"]?.list?.mapNotNull { it.str?.lowercase() }?.toSet() ?: emptySet()

    private fun insert(f: Folder, fe: Fetched): Long {
        val headerKey = fe.items.keys.firstOrNull { it.startsWith("BODY[HEADER") }
        val h = (fe.items[headerKey] as? V.Str)?.b?.let { Mime.headers(it) } ?: emptyList()
        val flags = flags(fe)
        val structure = fe.items["BODYSTRUCTURE"]?.let { runCatching { ImapParse.structure(it) }.getOrNull() }
        val leaves = structure?.let { leaves(it) } ?: emptyList()
        val layout = structure?.let { Layout.of(it) }
        val date = Mime.date(h.header("Date")) ?: fe.items["INTERNALDATE"]?.str?.let { Mime.date(it.replace('-', ' ')) } ?: System.currentTimeMillis()
        val from = Mime.addresses(h.header("From")).firstOrNull()
        return db.insert(
            Db.NewMsg(
                accountId = f.accountId, folderId = f.id, uid = fe.uid,
                messageId = Mime.ids(h.header("Message-ID")).firstOrNull().orEmpty(),
                inReplyTo = Mime.ids(h.header("In-Reply-To")).firstOrNull(),
                references = Mime.ids(h.header("References")),
                subject = Mime.decode(h.header("Subject").orEmpty()).trim(), from = from,
                to = Mime.addresses(h.header("To")), cc = Mime.addresses(h.header("Cc")), replyTo = Mime.addresses(h.header("Reply-To")),
                date = date, seen = "\\seen" in flags, flagged = "\\flagged" in flags, answered = "\\answered" in flags,
                size = fe.items["RFC822.SIZE"]?.str?.toLongOrNull() ?: 0,
                parts = leaves, textPart = layout?.text?.id, htmlPart = layout?.html?.id,
                hasAttachments = layout?.attachments?.any { it.name != null || !it.type.startsWith("text/") } == true,
                unsubscribe = h.header("List-Unsubscribe"),
            ),
        )
    }

    fun leaves(n: Node): List<Part> = when (n) {
        is Node.Leaf -> listOf(n.part)
        is Node.Multi -> n.children.flatMap { leaves(it) }
    }

    /** « 05-Dec-2026 » pour SEARCH SINCE. */
    private fun imapDate(ms: Long): String {
        val s = Mime.formatDate(ms, 0) // « Sat, 05 Dec 2026 … »
        val p = s.split(' ')
        return "${p[1]}-${p[2]}-${p[3]}"
    }

    /** Télécharge le texte et le HTML d'un message (dossier déjà sélectionné ou non). */
    fun load(imap: Imap, f: Folder, m: Msg): Msg {
        imap.select(f.raw)
        if (m.textPart == null && m.htmlPart == null) {
            // Structure inconnue : message entier (taille raisonnable), analysé ici.
            if (m.size > 10_000_000) throw IllegalStateException("Message trop lourd")
            val raw = imap.fetch("${m.uid}", "BODY.PEEK[]").firstOrNull()?.items?.get("BODY[]") as? V.Str ?: throw IllegalStateException("Message introuvable")
            val parsed = MimeParser.parse(raw.b)
            val l = Layout.of(parsed.root)
            val leaves = leaves(parsed.root)
            db.setStructure(m.id, leaves, l.text?.id, l.html?.id, l.attachments.isNotEmpty())
            val text = l.text?.let { parsed.text(it) }
            val html = l.html?.let { parsed.text(it) }
            return save(m.id, text, html)
        }
        val wanted = listOfNotNull(m.textPart, m.htmlPart)
        val fe = imap.fetch("${m.uid}", wanted.joinToString(" ") { "BODY.PEEK[$it]" }).firstOrNull() ?: throw IllegalStateException("Message introuvable")
        fun get(id: String?): String? {
            id ?: return null
            val p = m.parts.firstOrNull { it.id == id } ?: return null
            val b = (fe.items["BODY[$id]"] as? V.Str)?.b ?: return null
            return String(Codec.transfer(b, p.encoding), Codec.charset(p.charset))
        }
        return save(m.id, get(m.textPart), get(m.htmlPart))
    }

    private fun save(id: Long, text: String?, html: String?): Msg {
        text?.let { db.bodyFile(id, false).writeText(it) }
        html?.let { db.bodyFile(id, true).writeText(it) }
        val preview = Text.preview(text?.takeIf { it.isNotBlank() } ?: html?.let { Text.htmlToText(it) } ?: "")
        db.setLoaded(id, preview)
        return db.message(id)!!
    }

    /** Corps d'un message, téléchargé si besoin (ouverture d'un message). */
    suspend fun ensureBody(m: Msg): Msg {
        if (m.loaded) return m
        val a = db.account(m.accountId) ?: return m
        val f = db.folder(m.folderId) ?: return m
        if (m.uid <= 0) return m
        return Session.lock(a.id).withLock { Session.imap(db, a).use { load(it, f, m) } }
    }

    /** Contenu décodé d'une partie (pièce jointe, image intégrée), gardé dans le cache. */
    suspend fun part(m: Msg, p: Part): File {
        val dir = File(App.instance.cacheDir, "att/${m.id}/${p.id}").apply { mkdirs() }
        val name = safeName(p.name ?: defaultName(p))
        val file = File(dir, name)
        if (file.exists() && file.length() > 0) return file
        val a = db.account(m.accountId) ?: throw IllegalStateException("Compte supprimé")
        val f = db.folder(m.folderId) ?: throw IllegalStateException("Dossier introuvable")
        if (m.uid <= 0) throw IllegalStateException("Message en cours de déplacement, réessaie dans un instant")
        Session.lock(a.id).withLock {
            Session.imap(db, a).use { imap ->
                imap.select(f.raw)
                val fe = imap.fetch("${m.uid}", "BODY.PEEK[${p.id}]").firstOrNull()
                val b = (fe?.items?.get("BODY[${p.id}]") as? V.Str)?.b ?: throw IllegalStateException("Pièce jointe introuvable")
                val tmp = File(dir, "$name.part")
                tmp.writeBytes(Codec.transfer(b, p.encoding))
                tmp.renameTo(file)
            }
        }
        return file
    }

    fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().take(120).ifEmpty { "piece-jointe" }

    fun defaultName(p: Part): String = when {
        p.type == "message/rfc822" -> "message.eml"
        p.isImage -> "image." + p.type.substringAfter('/')
        p.type == "text/calendar" -> "invitation.ics"
        p.isText -> "texte.txt"
        else -> "piece-jointe"
    }

    /**
     * Recherche sur le serveur dans un dossier (objet, expéditeur, corps) ; les messages trouvés sont
     * ajoutés à la base. Renvoie les identifiants locaux trouvés.
     */
    suspend fun searchServer(folderId: Long, query: String): List<Long> {
        val f = db.folder(folderId) ?: return emptyList()
        val a = db.account(f.accountId) ?: return emptyList()
        return Session.lock(a.id).withLock {
            Session.imap(db, a).use { imap ->
                imap.select(f.raw)
                val q = Imap.Lit(query.trim())
                val uids = imap.search("OR", "OR", "SUBJECT", q, "FROM", q, "TEXT", q).sorted().takeLast(100)
                val local = db.uids(f.id)
                val missing = uids.filter { it !in local }
                for (chunk in missing.chunked(50)) for (fe in imap.fetch(Imap.set(chunk), ITEMS)) insert(f, fe)
                App.instance.touch()
                val after = db.uids(f.id)
                uids.mapNotNull { after[it]?.get(0) }
            }
        }
    }
}
