package fr.musique.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Sauvegarde de la file d'attente et de la position, restaurées au démarrage du service. */
class QueueStore(ctx: Context) {
    private val file = File(ctx.filesDir, "queue.json")
    private val sp = ctx.getSharedPreferences("queue", Context.MODE_PRIVATE)

    class Saved(val items: List<MediaItem>, val index: Int, val position: Long, val shuffle: Boolean, val repeat: Int)

    /** Instantané des éléments (fil principal), à écrire ensuite avec [writeItems] hors du fil principal. */
    fun snapshot(player: Player): String {
        val arr = JSONArray()
        for (i in 0 until player.mediaItemCount) {
            val it = player.getMediaItemAt(i)
            val m = it.mediaMetadata
            arr.put(JSONObject().apply {
                put("p", it.mediaId)
                put("u", (it.requestMetadata.mediaUri ?: it.localConfiguration?.uri)?.toString() ?: "")
                put("t", m.title?.toString() ?: "")
                put("a", m.artist?.toString() ?: "")
                put("l", m.albumTitle?.toString() ?: "")
                put("aa", m.albumArtist?.toString() ?: "")
                put("d", m.durationMs ?: 0L)
            })
        }
        return arr.toString()
    }

    fun writeItems(json: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json)
        tmp.renameTo(file)
    }

    fun savePosition(player: Player) {
        sp.edit()
            .putInt("index", player.currentMediaItemIndex)
            .putLong("pos", player.currentPosition.coerceAtLeast(0))
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .putInt("repeat", player.repeatMode)
            .apply()
    }

    fun load(): Saved? = runCatching {
        if (!file.exists()) return null
        val arr = JSONArray(file.readText())
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val uri = o.optString("u").takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return@mapNotNull null
            Items.build(o.getString("p"), uri, o.optString("t"), o.optString("a"), o.optString("l"), o.optString("aa"), o.optLong("d"))
        }
        if (items.isEmpty()) return null
        Saved(
            items,
            sp.getInt("index", 0).coerceIn(0, items.size - 1),
            sp.getLong("pos", 0),
            sp.getBoolean("shuffle", false),
            sp.getInt("repeat", Player.REPEAT_MODE_OFF),
        )
    }.getOrNull()
}
