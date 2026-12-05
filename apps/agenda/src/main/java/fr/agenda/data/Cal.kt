package fr.agenda.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract.CalendarAlerts
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import java.util.TimeZone

/** Un agenda du téléphone : à nous (local, ou abonnement), ou synchronisé par un compte (Google…). */
data class CalInfo(
    val id: Long,
    val name: String,
    val color: Int,
    val accountName: String,
    val accountType: String,
    val access: Int,
    val visible: Boolean,
    /** Abonnement : adresse du fichier .ics. */
    val url: String = "",
    /** Abonnement : dernière mise à jour réussie (ms). */
    val lastSync: Long = 0,
    /** Abonnement : dernière erreur. */
    val error: String = "",
) {
    val ours get() = accountType == android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL && accountName == Cal.ACCOUNT
    val subscription get() = ours && url.isNotEmpty()
    val writable get() = access >= Calendars.CAL_ACCESS_CONTRIBUTOR && !subscription
}

/** Un événement tel qu'on l'édite. */
data class Draft(
    val id: Long = 0,
    val calendarId: Long = 0,
    val title: String = "",
    val location: String = "",
    val description: String = "",
    val allDay: Boolean = false,
    /** Début et fin (ms). Jour entier : minuit UTC du premier jour et du lendemain du dernier. */
    val start: Long = 0,
    val end: Long = 0,
    val tz: String = TimeZone.getDefault().id,
    val rrule: String? = null,
    val reminders: List<Int> = emptyList(),
    val color: Int = 0,
)

/**
 * Accès au calendrier d'Android (CalendarContract). Les agendas de l'app sont des agendas « locaux »
 * du compte [ACCOUNT], écrits en tant qu'adaptateur de synchronisation ; ceux des comptes (Google,
 * DAVx⁵…) s'écrivent comme une app ordinaire et se synchronisent d'eux-mêmes.
 */
object Cal {
    const val ACCOUNT = "Agenda"
    private val UTC = TimeZone.getTimeZone("UTC")

    fun granted(ctx: Context) = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun asSync(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(android.provider.CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    // ------------------------------------------------------------------ agendas

    fun calendars(ctx: Context): List<CalInfo> {
        val proj = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.CALENDAR_COLOR, Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE,
            Calendars.CAL_SYNC1, Calendars.CAL_SYNC2, Calendars.CAL_SYNC3,
        )
        return ctx.contentResolver.query(Calendars.CONTENT_URI, proj, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(
                    CalInfo(
                        c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(),
                        c.getInt(5), c.getInt(6) == 1, c.getString(7).orEmpty(), c.getString(8)?.toLongOrNull() ?: 0, c.getString(9).orEmpty(),
                    ),
                )
            }
        }.orEmpty().sortedWith(compareBy({ !it.ours }, { it.accountName.lowercase() }, { it.subscription }, { it.name.lowercase() }))
    }

    /** Premier lancement : un agenda « Perso » si le téléphone n'en a aucun où écrire. */
    fun ensureDefault(ctx: Context, color: Int) {
        if (calendars(ctx).none { it.writable }) create(ctx, "Perso", color)
    }

    fun create(ctx: Context, name: String, color: Int, url: String = ""): Long {
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, name)
            put(Calendars.CALENDAR_DISPLAY_NAME, name)
            put(Calendars.CALENDAR_COLOR, color)
            put(Calendars.CALENDAR_ACCESS_LEVEL, if (url.isEmpty()) Calendars.CAL_ACCESS_OWNER else Calendars.CAL_ACCESS_READ)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
            if (url.isNotEmpty()) put(Calendars.CAL_SYNC1, url)
        }
        val uri = ctx.contentResolver.insert(asSync(Calendars.CONTENT_URI), v) ?: error("Agenda non créé")
        return ContentUris.parseId(uri)
    }

    fun edit(ctx: Context, cal: CalInfo, name: String? = null, color: Int? = null) {
        val v = ContentValues().apply {
            name?.let { put(Calendars.CALENDAR_DISPLAY_NAME, it); put(Calendars.NAME, it) }
            color?.let { put(Calendars.CALENDAR_COLOR, it) }
        }
        val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, cal.id)
        ctx.contentResolver.update(if (cal.ours) asSync(uri) else uri, v, null, null)
    }

    fun setVisible(ctx: Context, cal: CalInfo, visible: Boolean) {
        val uri = ContentUris.withAppendedId(Calendars.CONTENT_URI, cal.id)
        ctx.contentResolver.update(if (cal.ours) asSync(uri) else uri, ContentValues().apply { put(Calendars.VISIBLE, if (visible) 1 else 0) }, null, null)
    }

    /** Supprime un agenda de l'app et ses événements. */
    fun delete(ctx: Context, cal: CalInfo) {
        if (!cal.ours) return
        ctx.contentResolver.delete(asSync(ContentUris.withAppendedId(Calendars.CONTENT_URI, cal.id)), null, null)
    }

    fun syncState(ctx: Context, calId: Long, ok: Boolean, error: String) {
        val v = ContentValues().apply {
            if (ok) put(Calendars.CAL_SYNC2, System.currentTimeMillis().toString())
            put(Calendars.CAL_SYNC3, error)
        }
        ctx.contentResolver.update(asSync(ContentUris.withAppendedId(Calendars.CONTENT_URI, calId)), v, null, null)
    }

    // ------------------------------------------------------------------ occurrences

    /** Occurrences des agendas visibles entre les jours [from] et [to] (inclus). */
    fun instances(ctx: Context, from: Int, to: Int): List<Item> {
        val begin = Days.at(Days.add(from, -1), 0)
        val end = Days.at(Days.add(to, 2), 0)
        val uri = Instances.CONTENT_URI.buildUpon().appendPath(begin.toString()).appendPath(end.toString()).build()
        val proj = arrayOf(
            Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.TITLE, Instances.ALL_DAY,
            Instances.DISPLAY_COLOR, Instances.EVENT_LOCATION, Instances.CALENDAR_ID, Instances.RRULE,
        )
        return ctx.contentResolver.query(uri, proj, "${Instances.VISIBLE} = 1", null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val b = c.getLong(1)
                    val e = maxOf(c.getLong(2), b)
                    val allDay = c.getInt(4) == 1
                    val item = if (allDay) {
                        val sd = Days.dayOf(b, UTC)
                        Item(Kind.EVENT, c.getString(3).orEmpty().ifEmpty { "(Sans titre)" }, sd, maxOf(sd, Days.dayOf(e - 1, UTC)), true)
                    } else {
                        val sd = Days.dayOf(b)
                        val ed = Days.dayOf(maxOf(b, e - 1))
                        val endMin = if (Days.dayOf(e) != ed) 1440 else Days.minuteOf(e)
                        Item(Kind.EVENT, c.getString(3).orEmpty().ifEmpty { "(Sans titre)" }, sd, ed, false, Days.minuteOf(b), endMin)
                    }
                    if (item.endDay < from || item.startDay > to) continue
                    add(item.copy(
                        color = c.getInt(5), location = c.getString(6).orEmpty(), id = c.getLong(0), begin = b, end = e,
                        calendarId = c.getLong(7), repeats = !c.getString(8).isNullOrEmpty(),
                    ))
                }
            }
        }.orEmpty()
    }

    // ------------------------------------------------------------------ événements

    fun event(ctx: Context, id: Long): Draft? {
        val proj = arrayOf(
            Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.ALL_DAY, Events.DTSTART, Events.DTEND,
            Events.DURATION, Events.EVENT_TIMEZONE, Events.RRULE, Events.CALENDAR_ID, Events.DISPLAY_COLOR,
        )
        val d = ctx.contentResolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, id), proj, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return null
            val start = c.getLong(4)
            val end = if (!c.isNull(5) && c.getLong(5) > 0) c.getLong(5)
            else start + (c.getString(6)?.let { runCatching { Ics.duration(it) }.getOrNull() } ?: 0)
            Draft(
                id = id, calendarId = c.getLong(9), title = c.getString(0).orEmpty(), location = c.getString(1).orEmpty(),
                description = c.getString(2).orEmpty(), allDay = c.getInt(3) == 1, start = start, end = maxOf(end, start),
                tz = c.getString(7) ?: TimeZone.getDefault().id, rrule = c.getString(8)?.takeIf { it.isNotEmpty() }, color = c.getInt(10),
            )
        } ?: return null
        val rem = ctx.contentResolver.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES), "${Reminders.EVENT_ID} = ?", arrayOf(id.toString()), null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getInt(0)) }
        }.orEmpty()
        return d.copy(reminders = rem.map { if (it < 0) 10 else it }.distinct().sorted())
    }

    private fun values(d: Draft, withTimes: Boolean = true) = ContentValues().apply {
        put(Events.CALENDAR_ID, d.calendarId)
        put(Events.TITLE, d.title)
        put(Events.EVENT_LOCATION, d.location)
        put(Events.DESCRIPTION, d.description)
        put(Events.ALL_DAY, if (d.allDay) 1 else 0)
        if (withTimes) {
            put(Events.DTSTART, d.start)
            put(Events.EVENT_TIMEZONE, if (d.allDay) "UTC" else d.tz)
            if (d.rrule != null) {
                put(Events.RRULE, d.rrule)
                put(Events.DURATION, Ics.providerDuration(d.end - d.start, d.allDay))
                putNull(Events.DTEND)
            } else {
                put(Events.DTEND, d.end)
                putNull(Events.RRULE)
                putNull(Events.DURATION)
            }
        }
        put(Events.HAS_ALARM, if (d.reminders.isEmpty()) 0 else 1)
    }

    private fun calUri(ctx: Context, calId: Long, uri: Uri) =
        if (calendars(ctx).firstOrNull { it.id == calId }?.ours == true) asSync(uri) else uri

    private fun saveReminders(ctx: Context, eventId: Long, calId: Long, list: List<Int>) {
        val cr = ctx.contentResolver
        cr.delete(calUri(ctx, calId, Reminders.CONTENT_URI), "${Reminders.EVENT_ID} = ?", arrayOf(eventId.toString()))
        list.distinct().forEach { m ->
            cr.insert(calUri(ctx, calId, Reminders.CONTENT_URI), ContentValues().apply {
                put(Reminders.EVENT_ID, eventId)
                put(Reminders.MINUTES, m)
                put(Reminders.METHOD, Reminders.METHOD_ALERT)
            })
        }
    }

    /** Crée l'événement, ou modifie toute la série ([original] : l'événement avant modification). */
    fun save(ctx: Context, d: Draft, original: Draft? = null): Long {
        val cr = ctx.contentResolver
        if (d.id == 0L) {
            val uri = cr.insert(calUri(ctx, d.calendarId, Events.CONTENT_URI), values(d)) ?: error("Événement non enregistré")
            val id = ContentUris.parseId(uri)
            saveReminders(ctx, id, d.calendarId, d.reminders)
            return id
        }
        // Changement d'agenda : Android ne déplace pas un événement d'un compte à l'autre ; on le recrée.
        if (original != null && original.calendarId != d.calendarId) {
            val id = save(ctx, d.copy(id = 0))
            delete(ctx, original.id, original.calendarId)
            return id
        }
        cr.update(calUri(ctx, d.calendarId, ContentUris.withAppendedId(Events.CONTENT_URI, d.id)), values(d), null, null)
        saveReminders(ctx, d.id, d.calendarId, d.reminders)
        return d.id
    }

    /** Modifie une seule occurrence d'une série (exception), commençant à [instance]. */
    fun saveOccurrence(ctx: Context, seriesId: Long, instance: Long, d: Draft): Long {
        val v = values(d.copy(rrule = null)).apply {
            remove(Events.CALENDAR_ID)
            put(Events.ORIGINAL_INSTANCE_TIME, instance)
        }
        val uri = ctx.contentResolver.insert(calUri(ctx, d.calendarId, ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, seriesId)), v)
            ?: error("Occurrence non enregistrée")
        val id = ContentUris.parseId(uri)
        if (id > 0) saveReminders(ctx, id, d.calendarId, d.reminders)
        return id
    }

    /** Supprime une seule occurrence d'une série. */
    fun deleteOccurrence(ctx: Context, seriesId: Long, calId: Long, instance: Long) {
        val v = ContentValues().apply {
            put(Events.ORIGINAL_INSTANCE_TIME, instance)
            put(Events.STATUS, Events.STATUS_CANCELED)
        }
        ctx.contentResolver.insert(calUri(ctx, calId, ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, seriesId)), v)
    }

    fun delete(ctx: Context, id: Long, calId: Long) {
        ctx.contentResolver.delete(calUri(ctx, calId, ContentUris.withAppendedId(Events.CONTENT_URI, id)), null, null)
    }

    // ------------------------------------------------------------------ imports et abonnements

    private fun icsValues(calId: Long, e: IcsEvent) = ContentValues().apply {
        put(Events.CALENDAR_ID, calId)
        put(Events.TITLE, e.title)
        put(Events.DESCRIPTION, e.description)
        put(Events.EVENT_LOCATION, e.location)
        put(Events.ALL_DAY, if (e.allDay) 1 else 0)
        put(Events.DTSTART, e.start)
        put(Events.EVENT_TIMEZONE, if (e.allDay) "UTC" else e.tz)
        if (e.rrule != null) {
            put(Events.RRULE, e.rrule)
            put(Events.DURATION, Ics.providerDuration(e.durationMs, e.allDay))
            Ics.exdate(e.exdates)?.let { put(Events.EXDATE, it) }
        } else put(Events.DTEND, e.end)
        if (e.uid.isNotEmpty()) put(Events.UID_2445, e.uid)
    }

    /** Importe des événements dans un agenda ; ceux déjà présents (même UID) sont ignorés. Renvoie le nombre ajouté. */
    fun import(ctx: Context, calId: Long, events: List<IcsEvent>): Int {
        val cr = ctx.contentResolver
        val known = cr.query(Events.CONTENT_URI, arrayOf(Events.UID_2445), "${Events.CALENDAR_ID} = ? AND ${Events.DELETED} = 0", arrayOf(calId.toString()), null)?.use { c ->
            buildSet { while (c.moveToNext()) c.getString(0)?.let { add(it) } }
        }.orEmpty()
        val fresh = events.filter { it.uid.isEmpty() || it.uid !in known }
        val uri = calUri(ctx, calId, Events.CONTENT_URI)
        fresh.chunked(200).forEach { chunk ->
            val ops = ArrayList(chunk.map { ContentProviderOperation.newInsert(uri).withValues(icsValues(calId, it)).build() })
            cr.applyBatch(android.provider.CalendarContract.AUTHORITY, ops)
        }
        return fresh.size
    }

    /** Abonnement : remplace tout le contenu de l'agenda par [events]. */
    fun replace(ctx: Context, calId: Long, events: List<IcsEvent>) {
        val cr = ctx.contentResolver
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newDelete(asSync(Events.CONTENT_URI)).withSelection("${Events.CALENDAR_ID} = ?", arrayOf(calId.toString())).build()
        events.forEach { ops += ContentProviderOperation.newInsert(asSync(Events.CONTENT_URI)).withValues(icsValues(calId, it)).build() }
        ops.chunked(300).forEach { cr.applyBatch(android.provider.CalendarContract.AUTHORITY, ArrayList(it)) }
    }

    // ------------------------------------------------------------------ rappels

    data class Alert(val id: Long, val eventId: Long, val begin: Long, val end: Long, val title: String, val location: String, val allDay: Boolean)

    /** Rappels arrivés à échéance et pas encore montrés. */
    fun dueAlerts(ctx: Context, now: Long): List<Alert> {
        val proj = arrayOf(
            CalendarAlerts._ID, CalendarAlerts.EVENT_ID, CalendarAlerts.BEGIN, CalendarAlerts.END,
            CalendarAlerts.TITLE, CalendarAlerts.EVENT_LOCATION, CalendarAlerts.ALL_DAY,
        )
        return ctx.contentResolver.query(
            CalendarAlerts.CONTENT_URI, proj,
            "${CalendarAlerts.STATE} = ? AND ${CalendarAlerts.ALARM_TIME} <= ?",
            arrayOf(CalendarAlerts.STATE_SCHEDULED.toString(), now.toString()), "${CalendarAlerts.BEGIN} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) add(Alert(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getString(4).orEmpty(), c.getString(5).orEmpty(), c.getInt(6) == 1))
            }
        }.orEmpty()
    }

    fun alertState(ctx: Context, alertId: Long, state: Int) {
        ctx.contentResolver.update(ContentUris.withAppendedId(CalendarAlerts.CONTENT_URI, alertId), ContentValues().apply { put(CalendarAlerts.STATE, state) }, null, null)
    }
}
