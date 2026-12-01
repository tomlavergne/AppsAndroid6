package fr.musique.tags

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Accès aléatoire en lecture/écriture : fichier direct ou descripteur SAF. */
interface SeekableIo : Closeable {
    fun size(): Long
    fun read(pos: Long, len: Int): ByteArray
    fun write(pos: Long, data: ByteArray, off: Int = 0, len: Int = data.size)
    fun truncate(size: Long)
    fun flush()
}

class ChannelIo(
    private val reader: FileChannel,
    private val writer: FileChannel,
    private val onClose: Closeable,
) : SeekableIo {
    override fun size() = reader.size()

    override fun read(pos: Long, len: Int): ByteArray {
        val buf = ByteBuffer.allocate(len)
        while (buf.hasRemaining()) {
            val n = reader.read(buf, pos + buf.position())
            if (n < 0) break
        }
        return if (buf.position() == len) buf.array() else buf.array().copyOf(buf.position())
    }

    override fun write(pos: Long, data: ByteArray, off: Int, len: Int) {
        val buf = ByteBuffer.wrap(data, off, len)
        var p = pos
        while (buf.hasRemaining()) p += writer.write(buf, p)
    }

    override fun truncate(size: Long) { writer.truncate(size) }
    override fun flush() { writer.force(true) }
    override fun close() = onClose.close()

    companion object {
        fun of(raf: RandomAccessFile) = ChannelIo(raf.channel, raf.channel, raf)
    }
}

/** Lecture et réécriture des tags d'un MP3. */
object Mp3TagFile {
    private const val PADDING = 2048
    private const val CHUNK = 256 * 1024

    fun readTag(io: SeekableIo): Id3Tag? {
        if (io.size() < 10) return null
        val total = Id3.tagSize(io.read(0, 10))
        if (total == 0 || total > io.size()) return null
        return Id3.parse(io.read(0, total))
    }

    fun readInfo(io: SeekableIo): TagInfo = Id3.info(readTag(io))

    /**
     * Écrit la modification.
     * - Si le nouveau tag tient dans l'ancien (remplissage compris), seul le début du fichier est réécrit.
     * - Sinon le fichier est d'abord copié dans [backup], puis réécrit entièrement (tag + audio décalé).
     *   En cas d'erreur pendant la réécriture, l'original est restauré depuis la copie.
     */
    fun write(io: SeekableIo, edit: TagEdit, backup: File) {
        val size = io.size()
        val oldTotal = if (size >= 10) Id3.tagSize(io.read(0, 10)).let { if (it > size) 0 else it } else 0
        val old = if (oldTotal > 0) Id3.parse(io.read(0, oldTotal.toInt())) else null
        val tag = Id3.applyEdit(old, edit)
        val needed = 10 + Id3.framesSize(tag)

        if (oldTotal > 0 && needed <= oldTotal) {
            io.write(0, Id3.serialize(tag, oldTotal))
        } else {
            copyToFile(io, backup)
            val newTag = Id3.serialize(tag, needed + PADDING)
            try {
                io.write(0, newTag)
                RandomAccessFile(backup, "r").use { src ->
                    val buf = ByteArray(CHUNK)
                    var from = oldTotal.toLong()
                    var to = newTag.size.toLong()
                    src.seek(from)
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        io.write(to, buf, 0, n)
                        from += n; to += n
                    }
                    io.truncate(to)
                }
            } catch (e: Exception) {
                restore(io, backup)
                throw IOException("Écriture interrompue, fichier d'origine restauré", e)
            }
        }
        updateV1(io, edit)
        io.flush()
        backup.delete()
    }

    private fun updateV1(io: SeekableIo, edit: TagEdit) {
        val size = io.size()
        if (size < 128 + 10) return
        val last = io.read(size - 128, 128)
        if (Id3.isV1(last)) io.write(size - 128, Id3.updateV1(last, edit))
    }

    private fun copyToFile(io: SeekableIo, dest: File) {
        dest.parentFile?.mkdirs()
        RandomAccessFile(dest, "rw").use { out ->
            out.setLength(0)
            var pos = 0L
            val size = io.size()
            while (pos < size) {
                val chunk = io.read(pos, minOf(CHUNK.toLong(), size - pos).toInt())
                if (chunk.isEmpty()) break
                out.write(chunk)
                pos += chunk.size
            }
            if (pos != size) throw IOException("Copie de sécurité incomplète")
            out.fd.sync()
        }
    }

    private fun restore(io: SeekableIo, backup: File) {
        RandomAccessFile(backup, "r").use { src ->
            val buf = ByteArray(CHUNK)
            var pos = 0L
            while (true) {
                val n = src.read(buf)
                if (n <= 0) break
                io.write(pos, buf, 0, n)
                pos += n
            }
            io.truncate(pos)
            io.flush()
        }
    }
}
