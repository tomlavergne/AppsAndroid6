package fr.dictaphone.rec

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import fr.dictaphone.App
import fr.dictaphone.data.Files
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import fr.dictaphone.data.Wave
import java.io.File
import java.nio.ByteBuffer

/** Mise en boîte M4A et coupe, sans réencoder (les trames AAC sont recopiées telles quelles). */
object Media {
    /** Durée d'une trame AAC (1 024 échantillons). */
    private const val FRAME_US = 1024L * 1_000_000 / Encoder.RATE

    /**
     * Recopie l'audio de [src] (ADTS ou M4A) dans le M4A [dst], de [fromUs] à [toUs].
     * Renvoie la durée obtenue, en millisecondes.
     */
    fun remux(src: File, dst: File, fromUs: Long = 0, toUs: Long = Long.MAX_VALUE): Long {
        val ex = MediaExtractor()
        var mux: MediaMuxer? = null
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IllegalStateException("Aucun son")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val m = MediaMuxer(dst.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            val out = m.addTrack(fmt)
            m.start()
            if (fromUs > 0) ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val max = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buf = ByteBuffer.allocate(maxOf(max, 64 * 1024))
            val info = MediaCodec.BufferInfo()
            var first = -1L
            var last = -1L
            while (true) {
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                val t = ex.sampleTime
                if (t >= toUs) break
                if (t + FRAME_US <= fromUs) { ex.advance(); continue }
                if (first < 0) first = t
                info.set(0, n, t - first, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                m.writeSampleData(out, buf, info)
                last = t - first
                ex.advance()
            }
            if (last < 0) throw IllegalStateException("Enregistrement vide")
            m.stop()
            return (last + FRAME_US) / 1000
        } catch (e: Exception) {
            dst.delete()
            throw e
        } finally {
            runCatching { mux?.release() }
            ex.release()
        }
    }

    /**
     * Range un enregistrement terminé (ou retrouvé après un arrêt brutal) : M4A, ligne en base, .aac supprimé.
     * Renvoie null s'il est trop court ou illisible.
     */
    fun finish(ctx: Context, key: String, recovered: Boolean): Rec? {
        val part = Files.part(ctx, key)
        val m4a = Files.m4a(ctx, key)
        val created = key.toLongOrNull() ?: System.currentTimeMillis()
        val db = App.instance.db
        val duration = runCatching { remux(part, m4a) }.getOrNull()
        if (duration == null || duration < 300) {
            part.delete(); m4a.delete(); Files.wave(ctx, key).delete()
            return null
        }
        part.delete()
        val name = Fmt.defaultName(created) + if (recovered) " (récupéré)" else ""
        val r = Rec(0, key, name, created, duration, m4a.length())
        if (db.has(key)) return null
        val id = db.insert(r)
        return r.copy(id = id)
    }

    /** Enregistrements interrompus (app arrêtée en plein enregistrement) : remis dans la liste. */
    fun recover(ctx: Context, current: String?): Int {
        val parts = Files.dir(ctx).listFiles { f -> f.name.endsWith(".aac") }.orEmpty()
        var n = 0
        for (p in parts) {
            val key = p.name.removeSuffix(".aac")
            if (key == current) continue
            if (finish(ctx, key, recovered = true) != null) n++
        }
        return n
    }

    /**
     * Coupe [r] entre [fromMs] et [toMs] : remplace l'original, ou crée une copie « (extrait) ».
     * Renvoie l'enregistrement obtenu.
     */
    fun trim(ctx: Context, r: Rec, fromMs: Long, toMs: Long, replace: Boolean): Rec {
        val db = App.instance.db
        val src = Files.m4a(ctx, r.key)
        val wave = Wave.slice(Files.readWave(ctx, r.key), fromMs, toMs)
        val key = if (replace) r.key else System.currentTimeMillis().toString()
        val tmp = File(Files.dir(ctx), "$key.tmp")
        val duration = remux(src, tmp, fromMs * 1000, toMs * 1000)
        val dst = Files.m4a(ctx, key)
        if (!tmp.renameTo(dst)) { tmp.delete(); throw IllegalStateException("Fichier non remplacé") }
        Files.wave(ctx, key).writeBytes(wave)
        return if (replace) {
            db.setMedia(r.id, duration, dst.length())
            r.copy(durationMs = duration, size = dst.length())
        } else {
            val copy = Rec(0, key, fr.dictaphone.data.Trim.copyName(r.name), r.created, duration, dst.length())
            copy.copy(id = db.insert(copy))
        }
    }
}
