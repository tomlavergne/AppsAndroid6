package fr.dictaphone.rec

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import fr.dictaphone.data.Adts
import fr.dictaphone.data.Wave
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder

/**
 * Micro → AAC-LC (44,1 kHz, mono, 96 kbit/s) écrit en trames ADTS dans [out], et forme d'onde dans [waveOut].
 *
 * MediaRecorder ne sait mettre en pause qu'à partir d'Android 7 : ici, la pause arrête la lecture
 * du micro sans couper le flux, et le son reprend juste après, sans trou.
 * Tout tourne sur un fil à part ; [onLevel] et [onError] sont appelés depuis ce fil.
 */
class Encoder(
    private val out: File,
    private val waveOut: File,
    private val onLevel: (Int) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    @Volatile var paused = false
    @Volatile private var stopping = false
    /** Échantillons enregistrés (pauses non comprises). */
    @Volatile var samples = 0L
        private set
    val elapsedMs get() = samples * 1000 / RATE

    private var thread: Thread? = null
    private lateinit var rec: AudioRecord
    private lateinit var codec: MediaCodec
    private lateinit var sink: BufferedOutputStream
    private lateinit var waveSink: BufferedOutputStream
    private val info = MediaCodec.BufferInfo()
    private val header = ByteArray(7)
    private var frame = ByteArray(2048)

    /** Prépare le micro et l'encodeur ; lève une exception si le micro est indisponible. */
    @SuppressLint("MissingPermission") // vérifiée par le service avant
    fun start() {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) throw IllegalStateException("Micro indisponible")
        rec = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, 32 * 1024))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("Micro indisponible") }
        val fmt = MediaFormat.createAudioFormat(MIME, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        try {
            codec = MediaCodec.createEncoderByType(MIME)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            rec.release(); throw e
        }
        sink = BufferedOutputStream(FileOutputStream(out, true), 64 * 1024)
        waveSink = BufferedOutputStream(FileOutputStream(waveOut, true), 256)
        // Premier démarrage du micro ici, pour signaler tout de suite un micro occupé.
        rec.startRecording()
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            release(); throw IllegalStateException("Le micro est utilisé par une autre app")
        }
        thread = Thread({ loop() }, "Encoder").apply { start() }
    }

    /** Termine proprement (dernières trames écrites) ; à appeler hors du fil principal. */
    fun stop() {
        stopping = true
        thread?.join(5000)
    }

    private fun loop() {
        val pcm = ShortArray(2048)
        var recording = true
        var peak = 0
        var inWindow = 0
        val window = RATE * Wave.STEP_MS / 1000
        var lastFlush = System.currentTimeMillis()
        try {
            while (!stopping) {
                if (paused) {
                    if (recording) { rec.stop(); recording = false }
                    drain(false)
                    Thread.sleep(40)
                    continue
                }
                if (!recording) {
                    rec.startRecording()
                    if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IllegalStateException("Le micro est utilisé par une autre app")
                    recording = true
                }
                val n = rec.read(pcm, 0, pcm.size)
                if (n < 0) throw IllegalStateException("Lecture du micro impossible ($n)")
                if (n == 0) continue
                for (i in 0 until n) {
                    val v = pcm[i].toInt().let { if (it < 0) -it else it }
                    if (v > peak) peak = v
                    if (++inWindow == window) {
                        val level = Wave.level(peak)
                        waveSink.write(level)
                        onLevel(level)
                        peak = 0; inWindow = 0
                    }
                }
                feed(pcm, n)
                drain(false)
                val now = System.currentTimeMillis()
                if (now - lastFlush > 1000) { sink.flush(); waveSink.flush(); lastFlush = now }
            }
            if (recording) rec.stop()
            endOfStream()
        } catch (e: Throwable) {
            onError(e)
        } finally {
            release()
        }
    }

    private fun feed(pcm: ShortArray, n: Int) {
        var off = 0
        while (off < n) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx < 0) { drain(false); continue }
            val buf = codec.getInputBuffer(idx)!!
            buf.clear()
            val count = minOf(n - off, buf.remaining() / 2)
            buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, off, count)
            codec.queueInputBuffer(idx, 0, count * 2, samples * 1_000_000 / RATE, 0)
            samples += count
            off += count
        }
    }

    private fun endOfStream() {
        var tries = 0
        while (tries++ < 100) {
            val idx = codec.dequeueInputBuffer(10_000)
            if (idx >= 0) {
                codec.queueInputBuffer(idx, 0, 0, samples * 1_000_000 / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(true)
                return
            }
            drain(false)
        }
    }

    /** Écrit les trames prêtes ; avec [eos], attend la dernière (3 s au plus). */
    private fun drain(eos: Boolean) {
        var waits = 0
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!eos || ++waits > 300) return
                continue
            }
            if (idx < 0) continue // format annoncé : rien à écrire en ADTS
            val buf = codec.getOutputBuffer(idx)
            if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val len = info.size + 7
                if (frame.size < info.size) frame = ByteArray(info.size)
                buf.position(info.offset)
                buf.limit(info.offset + info.size)
                buf.get(frame, 0, info.size)
                Adts.header(header, len, RATE, 1)
                sink.write(header)
                sink.write(frame, 0, info.size)
            }
            codec.releaseOutputBuffer(idx, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    private fun release() {
        runCatching { rec.release() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { sink.close() }
        runCatching { waveSink.close() }
    }

    companion object {
        const val RATE = 44100
        const val BITRATE = 96_000
        private const val MIME = MediaFormat.MIMETYPE_AUDIO_AAC
    }
}
