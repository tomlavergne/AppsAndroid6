package fr.lecture.epub

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Inflater

/**
 * Lecture d'un ZIP par accès direct, sur un FileChannel. Il peut venir d'un fichier ou d'un
 * descripteur SAF (content://, carte SD comprise), sans copier le livre ailleurs.
 * On ne lit que le répertoire central, puis chaque entrée à la demande.
 * Les lectures positionnelles sont sûres entre threads : le WebView demande les images en parallèle.
 */
class ZipReader(private val ch: FileChannel, private val onClose: Closeable? = null) : Closeable {
    class Entry(val name: String, val method: Int, val compressedSize: Long, val size: Long, val localOffset: Long)

    /** Entrées dans l'ordre du ZIP, par nom exact. */
    val entries: Map<String, Entry>
    private val lowercase: Map<String, Entry>

    init {
        entries = readCentralDirectory()
        lowercase = entries.values.associateBy { it.name.lowercase() }
    }

    /** Entrée par nom exact, sinon sans tenir compte de la casse (liens mal écrits dans certains EPUB). */
    fun find(name: String): Entry? = entries[name] ?: lowercase[name.lowercase()]

    fun read(name: String): ByteArray? = find(name)?.let(::read)

    fun read(e: Entry): ByteArray {
        val header = readFully(e.localOffset, 30)
        if (header.getInt(0) != LOCAL_SIG) throw IOException("En-tête ZIP invalide : ${e.name}")
        val start = e.localOffset + 30 + header.u16(26) + header.u16(28)
        if (e.compressedSize > Int.MAX_VALUE) throw IOException("Entrée trop grande : ${e.name}")
        val data = readFully(start, e.compressedSize.toInt()).array()
        return when (e.method) {
            0 -> data
            8 -> inflate(data, e.size)
            else -> throw IOException("Compression non gérée (${e.method}) : ${e.name}")
        }
    }

    private fun inflate(data: ByteArray, size: Long): ByteArray {
        val inf = Inflater(true)
        try {
            // Octet factice en fin d'entrée, exigé par Inflater en mode « nowrap ».
            inf.setInput(data.copyOf(data.size + 1))
            val out = ByteArrayOutputStream(if (size in 1..Int.MAX_VALUE) size.toInt() else data.size * 3)
            val buf = ByteArray(16 * 1024)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            inf.end()
        }
    }

    private fun readCentralDirectory(): Map<String, Entry> {
        val size = ch.size()
        if (size < 22) throw IOException("Fichier trop court pour être un EPUB")
        val tailLen = minOf(size, 22L + 65535L).toInt()
        val tail = readFully(size - tailLen, tailLen)
        val eocd = (tailLen - 22 downTo 0).firstOrNull { tail.getInt(it) == EOCD_SIG }
            ?: throw IOException("Ce fichier n'est pas un EPUB (ZIP illisible)")
        val count = tail.u16(eocd + 10)
        val cdSize = tail.u32(eocd + 12)
        val cdOffset = tail.u32(eocd + 16)
        if (cdOffset + cdSize > size) throw IOException("Répertoire ZIP hors du fichier")
        val cd = readFully(cdOffset, cdSize.toInt())
        val map = LinkedHashMap<String, Entry>(count * 2)
        var p = 0
        repeat(count) {
            if (p + 46 > cd.limit() || cd.getInt(p) != CENTRAL_SIG) throw IOException("Répertoire ZIP invalide")
            val nameLen = cd.u16(p + 28)
            val nameBytes = ByteArray(nameLen)
            for (k in 0 until nameLen) nameBytes[k] = cd.get(p + 46 + k)
            val name = String(nameBytes, Charsets.UTF_8)
            if (!name.endsWith("/")) {
                map[name] = Entry(name, cd.u16(p + 10), cd.u32(p + 20), cd.u32(p + 24), cd.u32(p + 42))
            }
            p += 46 + nameLen + cd.u16(p + 30) + cd.u16(p + 32)
        }
        return map
    }

    private fun readFully(pos: Long, len: Int): ByteBuffer {
        val buf = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        var at = pos
        while (buf.hasRemaining()) {
            val n = ch.read(buf, at)
            if (n < 0) throw EOFException("Fin de fichier inattendue")
            at += n
        }
        // Appel via Buffer : la variante de ByteBuffer (API 34+) n'existe pas sous Android 6.
        (buf as Buffer).flip()
        return buf
    }

    override fun close() {
        runCatching { ch.close() }
        runCatching { onClose?.close() }
    }

    private fun ByteBuffer.u16(i: Int) = getShort(i).toInt() and 0xffff
    private fun ByteBuffer.u32(i: Int) = getInt(i).toLong() and 0xffffffffL

    private companion object {
        const val LOCAL_SIG = 0x04034b50
        const val CENTRAL_SIG = 0x02014b50
        const val EOCD_SIG = 0x06054b50
    }
}
