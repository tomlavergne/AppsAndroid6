package fr.telephone.data

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog.Calls

/** Journal des appels du système. Méthodes bloquantes : hors du fil principal. */
object CallLogRepo {
    private val PROJECTION = arrayOf(
        Calls._ID, Calls.NUMBER, Calls.CACHED_NAME, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.PHONE_ACCOUNT_ID,
    )

    fun recent(ctx: Context, limit: Int = 600): List<CallEntry> = query(ctx, null, null, "${Calls.DATE} DESC LIMIT $limit")

    fun byIds(ctx: Context, ids: LongArray): List<CallEntry> =
        if (ids.isEmpty()) emptyList() else query(ctx, "${Calls._ID} IN (${ids.joinToString(",")})", null, "${Calls.DATE} DESC")

    private fun query(ctx: Context, selection: String?, args: Array<String>?, order: String): List<CallEntry> = runCatching {
        ctx.contentResolver.query(Calls.CONTENT_URI, PROJECTION, selection, args, order)?.use { c ->
            buildList {
                while (c.moveToNext()) add(
                    CallEntry(c.getLong(0), c.getString(1).orEmpty(), c.getString(2), c.getInt(3), c.getLong(4), c.getLong(5), c.getString(6))
                )
            }
        }.orEmpty()
    }.getOrDefault(emptyList())

    /** Appels manqués pas encore vus, le plus récent en premier. */
    fun newMissed(ctx: Context): List<CallEntry> =
        query(ctx, "${Calls.TYPE}=${Calls.MISSED_TYPE} AND ${Calls.NEW}=1", null, "${Calls.DATE} DESC")

    /** Appels manqués marqués comme vus (à l'ouverture des Récents). */
    fun markMissedSeen(ctx: Context) {
        runCatching {
            ctx.contentResolver.update(Calls.CONTENT_URI, ContentValues().apply { put(Calls.NEW, 0); put(Calls.IS_READ, 1) },
                "${Calls.TYPE}=${Calls.MISSED_TYPE} AND ${Calls.NEW}=1", null)
        }
    }

    fun delete(ctx: Context, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        runCatching { ctx.contentResolver.delete(Calls.CONTENT_URI, "${Calls._ID} IN (${ids.joinToString(",")})", null) }
    }

    fun clear(ctx: Context) {
        runCatching { ctx.contentResolver.delete(Calls.CONTENT_URI, null, null) }
    }

    /** Dernier numéro appelé (touche Appeler avec un clavier vide). */
    fun lastOutgoing(ctx: Context): String? =
        query(ctx, "${Calls.TYPE}=${Calls.OUTGOING_TYPE}", null, "${Calls.DATE} DESC LIMIT 1").firstOrNull()?.number
}
