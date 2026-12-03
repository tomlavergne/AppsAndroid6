package fr.contacts.data

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone as CPhone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts

/** Ligne de la liste des contacts. */
class Summary(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val sortKey: String,
    val starred: Boolean,
    val photo: String?,
    /** Tous ses comptes sont des SIM : lecture seule. */
    val sim: Boolean,
    val numbers: List<String>,
    val emails: List<String>,
) {
    val section: String get() = Names.section(sortKey)
}

/** Fiche brute d'un compte ; un contact en réunit une ou plusieurs (liaison). */
class Raw(val id: Long, val account: AccountRef) {
    val readOnly: Boolean get() = account.isSim
}

class GroupInfo(val id: Long, val title: String, val account: AccountRef, val count: Int, val readOnly: Boolean)

class Detail(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val starred: Boolean,
    val photoUri: String?,
    val raws: List<Raw>,
    /** Toutes les infos des fiches liées, sans doublons : pour l'affichage. */
    val card: Card,
    /** Fiche modifiable (la première hors SIM), null si le contact n'est que sur la SIM. */
    val edit: Raw?,
    val editCard: Card,
    /** Lignes uniques de la fiche modifiable : name, nick, org, note → identifiant. */
    val editIds: Map<String, Long>,
    val editGroups: Set<Long>,
    val groups: List<GroupInfo>,
    val toVoicemail: Boolean,
) {
    val numbers: List<String> get() = card.phones.map { it.value }
}

/** Changement de photo à l'enregistrement. */
sealed class PhotoChange {
    object None : PhotoChange()
    object Remove : PhotoChange()
    class Set(val jpeg: ByteArray) : PhotoChange()
}

/** Contacts du téléphone, en lecture et en écriture. Méthodes bloquantes : hors du fil principal. */
object Repo {
    private val DATA = arrayOf(Data._ID, Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4, Data.DATA5, Data.DATA6)

    // --- Liste ---

    fun list(ctx: Context, familyFirst: Boolean, sortByFamily: Boolean): List<Summary> {
        val cr = ctx.contentResolver
        val accounts = HashMap<Long, MutableList<String?>>()
        cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.DELETED}=0", null, null)?.use { c ->
            while (c.moveToNext()) accounts.getOrPut(c.getLong(0)) { ArrayList() } += c.getString(1)
        }
        val phones = HashMap<Long, MutableList<String>>()
        cr.query(CPhone.CONTENT_URI, arrayOf(CPhone.CONTACT_ID, CPhone.NUMBER), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(1)?.let { phones.getOrPut(c.getLong(0)) { ArrayList() } += it }
        }
        val emails = HashMap<Long, MutableList<String>>()
        cr.query(Email.CONTENT_URI, arrayOf(Email.CONTACT_ID, Email.ADDRESS), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(1)?.let { emails.getOrPut(c.getLong(0)) { ArrayList() } += it }
        }
        val nameCol = if (familyFirst) Contacts.DISPLAY_NAME_ALTERNATIVE else Contacts.DISPLAY_NAME_PRIMARY
        val sortCol = if (sortByFamily) Contacts.SORT_KEY_ALTERNATIVE else Contacts.SORT_KEY_PRIMARY
        val out = ArrayList<Summary>()
        cr.query(Contacts.CONTENT_URI, arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, nameCol, sortCol, Contacts.STARRED, Contacts.PHOTO_THUMBNAIL_URI, Contacts.DISPLAY_NAME_PRIMARY),
            null, null, "$sortCol COLLATE LOCALIZED ASC")?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(2) ?: c.getString(6) ?: phones[id]?.firstOrNull() ?: emails[id]?.firstOrNull() ?: "(Sans nom)"
                val acc = accounts[id].orEmpty()
                out += Summary(id, c.getString(1).orEmpty(), name, c.getString(3) ?: name, c.getInt(4) == 1, c.getString(5),
                    acc.isNotEmpty() && acc.all { Accounts.isSim(it) }, phones[id].orEmpty().distinctBy { Phone.normalize(it) }, emails[id].orEmpty())
            }
        }
        return out
    }

    // --- Fiche ---

    /** Identifiant du contact d'un lien (contacts/123, lookup, raw_contacts, data). */
    fun resolve(ctx: Context, uri: Uri): Long? = runCatching {
        val path = uri.path.orEmpty()
        val cr = ctx.contentResolver
        when {
            path.contains("/raw_contacts/") -> cr.query(ContentUris.withAppendedId(RawContacts.CONTENT_URI, ContentUris.parseId(uri)),
                arrayOf(RawContacts.CONTACT_ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
            path.contains("/data/") -> cr.query(ContentUris.withAppendedId(Data.CONTENT_URI, ContentUris.parseId(uri)),
                arrayOf(Data.CONTACT_ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
            else -> cr.query(uri, arrayOf(Contacts._ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
        }
    }.getOrNull()

    fun detail(ctx: Context, id: Long): Detail? {
        val cr = ctx.contentResolver
        val head = cr.query(ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED, Contacts.PHOTO_URI, Contacts.SEND_TO_VOICEMAIL), null, null, null)
            ?.use { c -> if (c.moveToFirst()) arrayOf<Any?>(c.getString(0), c.getString(1), c.getInt(2) == 1, c.getString(3), c.getInt(4) == 1) else null }
            ?: return null
        val raws = ArrayList<Raw>()
        cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf(id.toString()), "${RawContacts._ID} ASC")?.use { c ->
            while (c.moveToNext()) raws += Raw(c.getLong(0), AccountRef(c.getString(1), if (c.getString(1) == null) null else c.getString(2)))
        }
        val cards = LinkedHashMap<Long, Card>()
        val ids = HashMap<Long, HashMap<String, Long>>()
        val memberships = HashMap<Long, MutableSet<Long>>()
        raws.forEach { cards[it.id] = Card(); ids[it.id] = HashMap() }
        cr.query(Data.CONTENT_URI, DATA, "${Data.CONTACT_ID}=?", arrayOf(id.toString()), "${Data.IS_SUPER_PRIMARY} DESC, ${Data._ID} ASC")?.use { c ->
            while (c.moveToNext()) {
                val raw = c.getLong(1)
                val card = cards.getOrPut(raw) { Card() }
                val rowIds = ids.getOrPut(raw) { HashMap() }
                read(c.getLong(0), c.getString(2), (3..8).map { c.getString(it) }, card, rowIds, memberships.getOrPut(raw) { HashSet() })
            }
        }
        val groupTitles = groups(ctx).associateBy { it.id }
        val edit = raws.firstOrNull { !it.readOnly }
        val merged = merge(cards.values.toList())
        val allGroups = memberships.values.flatten().toSet().mapNotNull { groupTitles[it] }
        merged.groups.addAll(allGroups.map { it.title }.distinct())
        return Detail(
            id, (head[0] as String?).orEmpty(), (head[1] as String?) ?: merged.displayName().ifBlank { "(Sans nom)" }, head[2] as Boolean, head[3] as String?,
            raws, merged, edit, edit?.let { cards[it.id] } ?: Card(), edit?.let { ids[it.id] } ?: emptyMap(),
            edit?.let { memberships[it.id] } ?: emptySet(), allGroups, head[4] as Boolean,
        )
    }

    private fun read(rowId: Long, mime: String?, d: List<String?>, card: Card, ids: MutableMap<String, Long>, groups: MutableSet<Long>) {
        fun type() = d[1]?.toIntOrNull() ?: Types.CUSTOM
        when (mime) {
            StructuredName.CONTENT_ITEM_TYPE -> {
                card.formatted = d[0].orEmpty(); card.given = d[1].orEmpty(); card.family = d[2].orEmpty()
                card.prefix = d[3].orEmpty(); card.middle = d[4].orEmpty(); card.suffix = d[5].orEmpty()
                ids["name"] = rowId
            }
            CPhone.CONTENT_ITEM_TYPE -> d[0]?.takeIf { it.isNotBlank() }?.let { card.phones += Field(it, type(), d[2], rowId) }
            Email.CONTENT_ITEM_TYPE -> d[0]?.takeIf { it.isNotBlank() }?.let { card.emails += Field(it, type(), d[2], rowId) }
            StructuredPostal.CONTENT_ITEM_TYPE -> d[0]?.takeIf { it.isNotBlank() }?.let { card.addresses += Field(it, type(), d[2], rowId) }
            Website.CONTENT_ITEM_TYPE -> d[0]?.takeIf { it.isNotBlank() }?.let { card.websites += Field(it, type(), d[2], rowId) }
            Event.CONTENT_ITEM_TYPE -> d[0]?.takeIf { it.isNotBlank() }?.let { card.events += Field(it, type(), d[2], rowId) }
            Organization.CONTENT_ITEM_TYPE -> { card.company = d[0].orEmpty(); card.title = d[3].orEmpty(); ids["org"] = rowId }
            Nickname.CONTENT_ITEM_TYPE -> { card.nickname = d[0].orEmpty(); ids["nick"] = rowId }
            Note.CONTENT_ITEM_TYPE -> { card.note = d[0].orEmpty(); ids["note"] = rowId }
            GroupMembership.CONTENT_ITEM_TYPE -> d[0]?.toLongOrNull()?.let { groups += it }
        }
    }

    /** Réunit les fiches liées : chaque info une seule fois. */
    private fun merge(cards: List<Card>): Card {
        val out = Card()
        for (c in cards) {
            if (out.given.isBlank() && out.family.isBlank()) {
                out.prefix = c.prefix; out.given = c.given; out.middle = c.middle; out.family = c.family; out.suffix = c.suffix
            }
            if (out.formatted.isBlank()) out.formatted = c.formatted
            if (out.nickname.isBlank()) out.nickname = c.nickname
            if (out.company.isBlank()) out.company = c.company
            if (out.title.isBlank()) out.title = c.title
            if (c.note.isNotBlank() && !out.note.contains(c.note)) out.note = listOf(out.note, c.note).filter { it.isNotBlank() }.joinToString("\n\n")
            c.phones.forEach { p -> if (out.phones.none { Phone.same(it.value, p.value) }) out.phones += p }
            c.emails.forEach { e -> if (out.emails.none { it.value.equals(e.value, true) }) out.emails += e }
            c.addresses.forEach { a -> if (out.addresses.none { Names.fold(it.value) == Names.fold(a.value) }) out.addresses += a }
            c.websites.forEach { w -> if (out.websites.none { it.value.equals(w.value, true) }) out.websites += w }
            c.events.forEach { e -> if (out.events.none { it.value == e.value && it.type == e.type }) out.events += e }
        }
        return out
    }

    // --- Enregistrement ---

    /**
     * Enregistre [card] dans la fiche [raw] (modification, [before] = son état d'avant) ou dans
     * une nouvelle fiche du compte [account]. Renvoie l'identifiant du contact.
     */
    fun save(
        ctx: Context, raw: Raw?, account: AccountRef, card: Card, before: Card?, ids: Map<String, Long>,
        groups: Set<Long>, beforeGroups: Set<Long>, photo: PhotoChange,
    ): Long? {
        val ops = ArrayList<ContentProviderOperation>()
        val ref = if (raw == null) RawRef.New(ops.size) else RawRef.Existing(raw.id)
        if (raw == null) ops += insertRaw(account)
        ops += dataOps(ref, card, before ?: Card(), ids)
        groups.minus(beforeGroups).forEach { ops += insert(ref, GroupMembership.CONTENT_ITEM_TYPE, cv(GroupMembership.GROUP_ROW_ID to it)) }
        if (raw != null) beforeGroups.minus(groups).forEach {
            ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                .withSelection("${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID}=?",
                    arrayOf(raw.id.toString(), GroupMembership.CONTENT_ITEM_TYPE, it.toString())).build()
        }
        val cr = ctx.contentResolver
        val results = cr.applyBatch(ContactsContract.AUTHORITY, ops)
        val rawId = raw?.id ?: results[0].uri?.let { ContentUris.parseId(it) } ?: return null
        when (photo) {
            is PhotoChange.Set -> writePhoto(ctx, rawId, photo.jpeg)
            PhotoChange.Remove -> cr.delete(Data.CONTENT_URI, "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?", arrayOf(rawId.toString(), Photo.CONTENT_ITEM_TYPE))
            PhotoChange.None -> {}
        }
        val contactId = contactOf(ctx, rawId) ?: return null
        if (before == null || before.starred != card.starred) setStarred(ctx, contactId, card.starred)
        return contactId
    }

    private sealed class RawRef {
        class New(val index: Int) : RawRef()
        class Existing(val id: Long) : RawRef()
    }

    private fun insertRaw(account: AccountRef) = ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
        .withValue(RawContacts.ACCOUNT_TYPE, account.type)
        .withValue(RawContacts.ACCOUNT_NAME, account.name)
        .withYieldAllowed(true)
        .build()

    private fun cv(vararg pairs: Pair<String, Any?>) = ContentValues().apply {
        pairs.forEach { (k, v) ->
            when (v) {
                null -> putNull(k)
                is String -> put(k, v)
                is Int -> put(k, v)
                is Long -> put(k, v)
                else -> put(k, v.toString())
            }
        }
    }

    private fun insert(ref: RawRef, mime: String, values: ContentValues): ContentProviderOperation {
        val b = ContentProviderOperation.newInsert(Data.CONTENT_URI)
        when (ref) {
            is RawRef.New -> b.withValueBackReference(Data.RAW_CONTACT_ID, ref.index)
            is RawRef.Existing -> b.withValue(Data.RAW_CONTACT_ID, ref.id)
        }
        return b.withValue(Data.MIMETYPE, mime).withValues(values).build()
    }

    private fun update(id: Long, values: ContentValues) =
        ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Data.CONTENT_URI, id)).withValues(values).build()

    private fun delete(id: Long) = ContentProviderOperation.newDelete(ContentUris.withAppendedId(Data.CONTENT_URI, id)).build()

    private fun dataOps(ref: RawRef, card: Card, before: Card, ids: Map<String, Long>): List<ContentProviderOperation> {
        val ops = ArrayList<ContentProviderOperation>()
        fun single(key: String, mime: String, blank: Boolean, changed: Boolean, values: ContentValues) {
            val id = ids[key]
            when {
                id == null && !blank -> ops += insert(ref, mime, values)
                id != null && blank -> ops += delete(id)
                id != null && changed -> ops += update(id, values)
            }
        }
        val parts = listOf(card.prefix, card.given, card.middle, card.family, card.suffix)
        val nameBlank = parts.all { it.isBlank() }
        val nameValues = if (nameBlank && card.formatted.isNotBlank()) cv(StructuredName.DISPLAY_NAME to card.formatted.trim())
        else cv(
            StructuredName.DISPLAY_NAME to null,
            StructuredName.PREFIX to card.prefix.trim().ifEmpty { null }, StructuredName.GIVEN_NAME to card.given.trim().ifEmpty { null },
            StructuredName.MIDDLE_NAME to card.middle.trim().ifEmpty { null }, StructuredName.FAMILY_NAME to card.family.trim().ifEmpty { null },
            StructuredName.SUFFIX to card.suffix.trim().ifEmpty { null },
        )
        single("name", StructuredName.CONTENT_ITEM_TYPE, nameBlank && card.formatted.isBlank(),
            parts != listOf(before.prefix, before.given, before.middle, before.family, before.suffix) || (nameBlank && card.formatted != before.formatted), nameValues)
        single("nick", Nickname.CONTENT_ITEM_TYPE, card.nickname.isBlank(), card.nickname != before.nickname, cv(Nickname.NAME to card.nickname.trim()))
        single("org", Organization.CONTENT_ITEM_TYPE, card.company.isBlank() && card.title.isBlank(),
            card.company != before.company || card.title != before.title,
            cv(Organization.COMPANY to card.company.trim().ifEmpty { null }, Organization.TITLE to card.title.trim().ifEmpty { null }, Organization.TYPE to Organization.TYPE_WORK))
        single("note", Note.CONTENT_ITEM_TYPE, card.note.isBlank(), card.note != before.note, cv(Note.NOTE to card.note.trim()))

        fun multi(mime: String, now: List<Field>, was: List<Field>) {
            val keep = HashSet<Long>()
            for (f in now) {
                if (f.value.isBlank()) continue
                val values = cv(Data.DATA1 to f.value.trim(), Data.DATA2 to f.type, Data.DATA3 to if (f.type == Types.CUSTOM) f.label?.trim() else null)
                val old = was.firstOrNull { f.id != 0L && it.id == f.id }
                when {
                    old == null -> ops += insert(ref, mime, values)
                    old.value != f.value || old.type != f.type || old.label != f.label -> { keep += f.id; ops += update(f.id, values) }
                    else -> keep += f.id
                }
            }
            was.filter { it.id != 0L && it.id !in keep }.forEach { ops += delete(it.id) }
        }
        multi(CPhone.CONTENT_ITEM_TYPE, card.phones, before.phones)
        multi(Email.CONTENT_ITEM_TYPE, card.emails, before.emails)
        multi(StructuredPostal.CONTENT_ITEM_TYPE, card.addresses, before.addresses)
        multi(Website.CONTENT_ITEM_TYPE, card.websites, before.websites)
        multi(Event.CONTENT_ITEM_TYPE, card.events, before.events)
        return ops
    }

    /** Photo en grand format (le système en tire la vignette). */
    fun writePhoto(ctx: Context, rawId: Long, jpeg: ByteArray) {
        val uri = Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawId), RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
        ctx.contentResolver.openAssetFileDescriptor(uri, "rw")?.use { fd -> fd.createOutputStream().use { it.write(jpeg) } }
    }

    fun photoBytes(ctx: Context, contactId: Long): ByteArray? = runCatching {
        Contacts.openContactPhotoInputStream(ctx.contentResolver, ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId), true)?.use { it.readBytes() }
    }.getOrNull()

    private fun contactOf(ctx: Context, rawId: Long): Long? =
        ctx.contentResolver.query(ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawId), arrayOf(RawContacts.CONTACT_ID), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }

    fun setStarred(ctx: Context, contactId: Long, on: Boolean) {
        ctx.contentResolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId), ContentValues().apply { put(Contacts.STARRED, if (on) 1 else 0) }, null, null)
    }

    /** Appels renvoyés directement vers la messagerie (blocage d'Android, sans app de téléphone). */
    fun setToVoicemail(ctx: Context, contactId: Long, on: Boolean) {
        ctx.contentResolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId), ContentValues().apply { put(Contacts.SEND_TO_VOICEMAIL, if (on) 1 else 0) }, null, null)
    }

    fun delete(ctx: Context, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val ops = ArrayList(ids.map { ContentProviderOperation.newDelete(ContentUris.withAppendedId(Contacts.CONTENT_URI, it)).build() })
        ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    // --- Liaison des doublons ---

    private fun rawIds(ctx: Context, contactIds: Collection<Long>): List<Long> {
        if (contactIds.isEmpty()) return emptyList()
        return ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
            "${RawContacts.CONTACT_ID} IN (${contactIds.joinToString(",")}) AND ${RawContacts.DELETED}=0", null, null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }.orEmpty()
    }

    private fun aggregation(ctx: Context, raws: List<Long>, type: Int) {
        val ops = ArrayList<ContentProviderOperation>()
        for (i in raws.indices) for (j in i + 1 until raws.size) {
            ops += ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
                .withValue(AggregationExceptions.TYPE, type)
                .withValue(AggregationExceptions.RAW_CONTACT_ID1, raws[i])
                .withValue(AggregationExceptions.RAW_CONTACT_ID2, raws[j]).build()
        }
        if (ops.isNotEmpty()) ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    /** Lie plusieurs contacts en un seul (réversible : rien n'est supprimé). */
    fun join(ctx: Context, contactIds: Collection<Long>) = aggregation(ctx, rawIds(ctx, contactIds), AggregationExceptions.TYPE_KEEP_TOGETHER)

    /** Sépare les fiches liées d'un contact. */
    fun split(ctx: Context, contactId: Long) = aggregation(ctx, rawIds(ctx, listOf(contactId)), AggregationExceptions.TYPE_KEEP_SEPARATE)

    // --- Groupes ---

    fun groups(ctx: Context): List<GroupInfo> = runCatching {
        ctx.contentResolver.query(Groups.CONTENT_SUMMARY_URI,
            arrayOf(Groups._ID, Groups.TITLE, Groups.ACCOUNT_TYPE, Groups.ACCOUNT_NAME, Groups.SUMMARY_COUNT, Groups.GROUP_IS_READ_ONLY),
            "${Groups.DELETED}=0 AND ${Groups.AUTO_ADD}=0 AND ${Groups.FAVORITES}=0", null, "${Groups.TITLE} COLLATE LOCALIZED ASC")
            ?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val title = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                        add(GroupInfo(c.getLong(0), title, AccountRef(c.getString(2), if (c.getString(2) == null) null else c.getString(3)), c.getInt(4), c.getInt(5) == 1))
                    }
                }
            }.orEmpty()
    }.getOrDefault(emptyList())

    fun members(ctx: Context, groupId: Long): Set<Long> =
        ctx.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID),
            "${Data.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID}=?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()), null)
            ?.use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }.orEmpty()

    fun createGroup(ctx: Context, title: String, account: AccountRef): Long? =
        ctx.contentResolver.insert(Groups.CONTENT_URI, ContentValues().apply {
            put(Groups.TITLE, title.trim()); put(Groups.ACCOUNT_TYPE, account.type); put(Groups.ACCOUNT_NAME, account.name); put(Groups.GROUP_VISIBLE, 1)
        })?.let { ContentUris.parseId(it) }

    fun renameGroup(ctx: Context, id: Long, title: String) {
        ctx.contentResolver.update(ContentUris.withAppendedId(Groups.CONTENT_URI, id), ContentValues().apply { put(Groups.TITLE, title.trim()) }, null, null)
    }

    fun deleteGroup(ctx: Context, id: Long) {
        ctx.contentResolver.delete(ContentUris.withAppendedId(Groups.CONTENT_URI, id), null, null)
    }

    /**
     * Ajoute des contacts au groupe : il faut une fiche dans le compte du groupe. Renvoie le
     * nombre de contacts laissés de côté (aucune fiche dans ce compte).
     */
    fun addMembers(ctx: Context, group: GroupInfo, contactIds: Collection<Long>): Int {
        if (contactIds.isEmpty()) return 0
        val already = members(ctx, group.id)
        val raws = HashMap<Long, Long>()
        ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
            "${RawContacts.CONTACT_ID} IN (${contactIds.joinToString(",")}) AND ${RawContacts.DELETED}=0", null, null)?.use { c ->
            while (c.moveToNext()) {
                val acc = AccountRef(c.getString(2), if (c.getString(2) == null) null else c.getString(3))
                if (acc == group.account && !raws.containsKey(c.getLong(1))) raws[c.getLong(1)] = c.getLong(0)
            }
        }
        val ops = ArrayList<ContentProviderOperation>()
        raws.filterKeys { it !in already }.values.forEach { raw ->
            ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, raw)
                .withValue(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE).withValue(GroupMembership.GROUP_ROW_ID, group.id).build()
        }
        if (ops.isNotEmpty()) ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        return contactIds.count { it !in raws && it !in already }
    }

    fun removeMember(ctx: Context, groupId: Long, contactId: Long) {
        val raws = rawIds(ctx, listOf(contactId))
        if (raws.isEmpty()) return
        ctx.contentResolver.delete(Data.CONTENT_URI,
            "${Data.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID}=? AND ${Data.RAW_CONTACT_ID} IN (${raws.joinToString(",")})",
            arrayOf(GroupMembership.CONTENT_ITEM_TYPE, groupId.toString()))
    }

    // --- Import et export vCard ---

    /** Contacts prêts à écrire en vCard (photo et groupes compris). */
    fun export(ctx: Context, ids: Collection<Long>): List<Card> = ids.mapNotNull { id ->
        detail(ctx, id)?.let { d -> d.card.copy(starred = d.starred).also { it.photo = photoBytes(ctx, id) } }
    }

    /** Crée les contacts dans [account], par lots ; les groupes manquants sont créés. Renvoie le nombre importé. */
    fun import(ctx: Context, cards: List<Card>, account: AccountRef, progress: (Int) -> Unit = {}): Int {
        val groupIds = HashMap<String, Long>()
        groups(ctx).filter { it.account == account }.forEach { groupIds[Names.fold(it.title)] = it.id }
        var done = 0
        var batch = ArrayList<ContentProviderOperation>()
        val pending = ArrayList<Pair<Int, Card>>()
        fun flush() {
            if (batch.isEmpty()) return
            val results = ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, batch)
            for ((index, card) in pending) {
                val photo = card.photo ?: continue
                results[index].uri?.let { uri -> runCatching { writePhoto(ctx, ContentUris.parseId(uri), photo) } }
            }
            done += pending.size
            progress(done)
            batch = ArrayList(); pending.clear()
        }
        for (card in cards) {
            val index = batch.size
            batch += insertRaw(account)
            batch += dataOps(RawRef.New(index), card, Card(), emptyMap())
            card.groups.forEach { title ->
                val gid = groupIds.getOrPut(Names.fold(title)) { createGroup(ctx, title, account) ?: return@forEach }
                batch += insert(RawRef.New(index), GroupMembership.CONTENT_ITEM_TYPE, cv(GroupMembership.GROUP_ROW_ID to gid))
            }
            if (card.starred) batch += ContentProviderOperation.newUpdate(RawContacts.CONTENT_URI)
                .withSelection("${RawContacts._ID}=?", arrayOf("0")).withSelectionBackReference(0, index)
                .withValue(RawContacts.STARRED, 1).build()
            pending += index to card
            if (batch.size > 350) flush()
        }
        flush()
        return done
    }
}
