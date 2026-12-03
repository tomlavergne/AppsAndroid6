package fr.telephone.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import androidx.annotation.ChecksSdkIntAtLeast
import fr.telephone.App

/**
 * Numéros bloqués : liste du système (Android 7+), partagée avec le téléphone (appels compris).
 * Sous Android 6, liste propre à l'app. Méthodes bloquantes.
 */
object Blocklist {
    class Entry(val number: String, val id: Long)

    @ChecksSdkIntAtLeast(api = 24)
    private fun system(ctx: Context) = Build.VERSION.SDK_INT >= 24 &&
        runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(ctx) }.getOrDefault(false)

    fun isBlocked(ctx: Context, number: String): Boolean =
        if (system(ctx)) runCatching { BlockedNumberContract.isBlocked(ctx, number) }.getOrDefault(false)
        else App.instance.store.blockedLocal().any { Phone.same(it, number) }

    fun list(ctx: Context): List<Entry> {
        if (!system(ctx)) return App.instance.store.blockedLocal().map { Entry(it, -1) }
        return runCatching {
            ctx.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)
                ?.use { c -> buildList { while (c.moveToNext()) add(Entry(c.getString(1).orEmpty(), c.getLong(0))) } }.orEmpty()
        }.getOrDefault(emptyList())
    }

    fun block(ctx: Context, number: String) {
        if (isBlocked(ctx, number)) return
        if (system(ctx)) {
            runCatching {
                ctx.contentResolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) })
            }
        } else {
            App.instance.store.blockLocal(number)
        }
    }

    fun unblock(ctx: Context, e: Entry) {
        if (e.id >= 0 && system(ctx)) {
            runCatching { ctx.contentResolver.delete(BlockedNumbers.CONTENT_URI, "${BlockedNumbers.COLUMN_ID}=?", arrayOf(e.id.toString())) }
        } else {
            App.instance.store.unblockLocal(e.number)
        }
    }
}
