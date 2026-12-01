package fr.musique.tags

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Lecture et écriture des tags ID3v2 (2.2, 2.3, 2.4) et ID3v1, en Kotlin pur (testable sur JVM).
 *
 * Principe à l'écriture : les trames inconnues sont recopiées telles quelles, seules les trames
 * éditées sont remplacées. Un tag 2.3 ou 2.4 garde sa version ; un tag 2.2 ou absent devient 2.3.
 */
class Id3Frame(val id: String, val flags: Int, val data: ByteArray)

class Id3Tag(val major: Int, val frames: List<Id3Frame>)

/** Valeurs lues dans un fichier. */
data class TagInfo(
    val title: String = "",
    val artist: String = "",
    val albumArtist: String = "",
    val album: String = "",
    val track: String = "",
    val year: String = "",
    val genre: String = "",
    val cover: ByteArray? = null,
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
)

/** Modification à appliquer : null = inchangé, "" = supprimé. */
data class TagEdit(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val track: String? = null,
    val year: String? = null,
    val genre: String? = null,
    /** Image JPEG ou PNG à intégrer comme pochette (remplace les existantes). */
    val cover: ByteArray? = null,
    val removeCover: Boolean = false,
) {
    val isEmpty get() = title == null && artist == null && albumArtist == null && album == null &&
        track == null && year == null && genre == null && cover == null && !removeCover
}

object Id3 {
    private val LATIN1: Charset = Charsets.ISO_8859_1

    // ---------------------------------------------------------------- en-tête

    /** Taille totale du tag ID3v2 en tête de fichier (en-tête et pied compris), 0 s'il n'y en a pas. */
    fun tagSize(header: ByteArray): Int {
        if (header.size < 10 || header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() ||
            header[2] != '3'.code.toByte()
        ) return 0
        val major = header[3].toInt()
        if (major !in 2..4) return 0
        val footer = if (major == 4 && (header[5].toInt() and 0x10) != 0) 10 else 0
        return 10 + syncsafe(header, 6) + footer
    }

    // ---------------------------------------------------------------- lecture

    /** Analyse un tag complet (à partir de l'octet 0 : « ID3 »). */
    fun parse(bytes: ByteArray): Id3Tag? {
        if (tagSize(bytes) == 0) return null
        val major = bytes[3].toInt()
        val flags = bytes[5].toInt() and 0xFF
        val size = syncsafe(bytes, 6)
        var body = bytes.copyOfRange(10, minOf(10 + size, bytes.size))
        if ((flags and 0x80) != 0 && major < 4) body = deUnsync(body)
        var p = 0
        if ((flags and 0x40) != 0 && major >= 3 && body.size >= 4) {
            p = if (major == 3) 4 + int32(body, 0) else syncsafe(body, 0)
        }
        val idLen = if (major == 2) 3 else 4
        val hdr = if (major == 2) 6 else 10
        val frames = mutableListOf<Id3Frame>()
        while (p >= 0 && p + hdr <= body.size) {
            if (body[p].toInt() == 0) break // remplissage
            val id = String(body, p, idLen, LATIN1)
            if (!validId(id)) break
            val fsize = when (major) {
                2 -> int24(body, p + 3)
                3 -> int32(body, p + 4)
                else -> v24FrameSize(body, p)
            }
            val fflags = if (major == 2) 0 else ((body[p + 8].toInt() and 0xFF) shl 8) or (body[p + 9].toInt() and 0xFF)
            val start = p + hdr
            if (fsize < 0 || start + fsize > body.size) break
            frames += Id3Frame(id, fflags, body.copyOfRange(start, start + fsize))
            p = start + fsize
        }
        return Id3Tag(major, frames)
    }

    /** Certains logiciels écrivent des tailles non « syncsafe » en 2.4 : on prend celle qui tombe juste. */
    private fun v24FrameSize(body: ByteArray, p: Int): Int {
        val safe = syncsafe(body, p + 4)
        val plain = int32(body, p + 4)
        if (safe == plain) return safe
        fun landsWell(size: Int): Boolean {
            val next = p + 10 + size
            if (next == body.size) return true
            if (next > body.size) return false
            if (body[next].toInt() == 0) return true
            return next + 4 <= body.size && validId(String(body, next, 4, LATIN1))
        }
        return if (!landsWell(safe) && landsWell(plain)) plain else safe
    }

    private fun validId(id: String) = id.all { it in 'A'..'Z' || it in '0'..'9' }

    /** Contenu exploitable d'une trame (indicateur de longueur et désynchronisation retirés), null si chiffrée/compressée. */
    fun content(frame: Id3Frame, major: Int): ByteArray? {
        var d = frame.data
        when (major) {
            3 -> if ((frame.flags and 0x00C0) != 0) return null
            4 -> {
                if ((frame.flags and 0x000C) != 0) return null
                if ((frame.flags and 0x0001) != 0) d = if (d.size >= 4) d.copyOfRange(4, d.size) else ByteArray(0)
                if ((frame.flags and 0x0002) != 0) d = deUnsync(d)
            }
        }
        return d
    }

    fun info(tag: Id3Tag?): TagInfo {
        if (tag == null) return TagInfo()
        val m = tag.major
        fun text(vararg ids: String): String {
            for (id in ids) {
                val f = tag.frames.firstOrNull { it.id == id } ?: continue
                val c = content(f, m) ?: continue
                val s = decodeText(c)
                if (s.isNotBlank()) return s
            }
            return ""
        }
        val v2 = m == 2
        val year = if (v2) text("TYE") else text("TDRC", "TYER", "TDOR").take(4)
        var cover: ByteArray? = null
        var trackGain: Float? = null
        var albumGain: Float? = null
        for (f in tag.frames) {
            val c = content(f, m) ?: continue
            when (f.id) {
                "APIC", "PIC" -> if (cover == null || pictureType(c, f.id == "PIC") == 3) {
                    pictureData(c, f.id == "PIC")?.let { cover = it }
                }
                "TXXX", "TXX" -> {
                    val (desc, value) = userText(c) ?: continue
                    when (desc.uppercase()) {
                        "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGain(value)
                        "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGain(value)
                    }
                }
            }
        }
        return TagInfo(
            title = text(if (v2) "TT2" else "TIT2"),
            artist = text(if (v2) "TP1" else "TPE1"),
            albumArtist = text(if (v2) "TP2" else "TPE2"),
            album = text(if (v2) "TAL" else "TALB"),
            track = text(if (v2) "TRK" else "TRCK"),
            year = year,
            genre = Genres.clean(text(if (v2) "TCO" else "TCON")),
            cover = cover,
            trackGainDb = trackGain,
            albumGainDb = albumGain,
        )
    }

    private fun parseGain(s: String): Float? =
        s.trim().replace(',', '.').removeSuffix("dB").removeSuffix("db").trim().toFloatOrNull()

    /** Texte d'une trame T*** : octet d'encodage puis chaîne(s). Les valeurs multiples (2.4) sont jointes. */
    fun decodeText(c: ByteArray): String {
        if (c.isEmpty()) return ""
        val enc = c[0].toInt()
        val s = decode(enc, c, 1, c.size)
        return s.split('\u0000').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    }

    private fun userText(c: ByteArray): Pair<String, String>? {
        if (c.isEmpty()) return null
        val enc = c[0].toInt()
        val end = terminator(c, 1, enc)
        val desc = decode(enc, c, 1, end)
        val valueStart = end + termLen(enc)
        val value = if (valueStart < c.size) decode(enc, c, valueStart, c.size).trimEnd('\u0000') else ""
        return desc to value
    }

    private fun pictureType(c: ByteArray, v22: Boolean): Int {
        if (c.size < 5) return -1
        if (v22) return c[4].toInt() and 0xFF
        val mimeEnd = terminator(c, 1, 0)
        return if (mimeEnd + 1 < c.size) c[mimeEnd + 1].toInt() and 0xFF else -1
    }

    private fun pictureData(c: ByteArray, v22: Boolean): ByteArray? {
        if (c.size < 5) return null
        val enc = c[0].toInt()
        val typePos = if (v22) 4 else terminator(c, 1, 0) + 1
        if (typePos >= c.size) return null
        val descEnd = terminator(c, typePos + 1, enc)
        val start = descEnd + termLen(enc)
        if (start >= c.size) return null
        return c.copyOfRange(start, c.size)
    }

    private fun termLen(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    /** Position du terminateur de chaîne (ou fin des données). */
    private fun terminator(c: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < c.size) {
                if (c[i].toInt() == 0 && c[i + 1].toInt() == 0) return i
                i += 2
            }
            return c.size
        }
        for (i in from until c.size) if (c[i].toInt() == 0) return i
        return c.size
    }

    private fun decode(enc: Int, c: ByteArray, from: Int, to: Int): String {
        if (to <= from) return ""
        val cs = when (enc) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> LATIN1
        }
        return String(c, from, to - from, cs).trimEnd('\u0000')
    }

    // ---------------------------------------------------------------- écriture

    /** Applique une modification ; retourne la version écrite et la liste de trames. */
    fun applyEdit(tag: Id3Tag?, edit: TagEdit): Id3Tag {
        val major = if (tag == null || tag.major == 2) 3 else tag.major
        val frames: MutableList<Id3Frame> = when {
            tag == null -> mutableListOf()
            tag.major == 2 -> convertV22(tag)
            else -> tag.frames.toMutableList()
        }
        fun set(id: String, value: String?) {
            if (value == null) return
            val v = value.trim()
            val i = frames.indexOfFirst { it.id == id }
            frames.removeAll { it.id == id }
            if (v.isEmpty()) return
            val f = textFrame(id, v, major)
            if (i >= 0) frames.add(minOf(i, frames.size), f) else frames.add(firstPictureIndex(frames), f)
        }
        set("TIT2", edit.title)
        set("TPE1", edit.artist)
        set("TPE2", edit.albumArtist)
        set("TALB", edit.album)
        set("TRCK", edit.track)
        if (edit.year != null) {
            if (major == 4) {
                frames.removeAll { it.id == "TYER" }
                set("TDRC", edit.year)
            } else {
                frames.removeAll { it.id == "TDRC" || it.id == "TDAT" }
                set("TYER", edit.year)
            }
        }
        set("TCON", edit.genre)
        if (edit.removeCover || edit.cover != null) frames.removeAll { it.id == "APIC" }
        edit.cover?.let { frames.add(pictureFrame(it)) }
        return Id3Tag(major, frames)
    }

    private fun firstPictureIndex(frames: List<Id3Frame>): Int =
        frames.indexOfFirst { it.id == "APIC" }.let { if (it < 0) frames.size else it }

    private val V22_MAP = mapOf(
        "TT2" to "TIT2", "TP1" to "TPE1", "TP2" to "TPE2", "TAL" to "TALB", "TRK" to "TRCK",
        "TYE" to "TYER", "TCO" to "TCON", "TPA" to "TPOS", "TCM" to "TCOM", "COM" to "COMM",
        "ULT" to "USLT", "TXX" to "TXXX",
    )

    /** Convertit les trames utiles d'un tag 2.2 (texte et image), les autres sont abandonnées. */
    private fun convertV22(tag: Id3Tag): MutableList<Id3Frame> {
        val out = mutableListOf<Id3Frame>()
        for (f in tag.frames) {
            val mapped = V22_MAP[f.id]
            if (mapped != null) {
                out += Id3Frame(mapped, 0, f.data)
            } else if (f.id == "PIC" && f.data.size > 5) {
                val fmt = String(f.data, 1, 3, LATIN1).uppercase()
                val mime = if (fmt == "PNG") "image/png" else "image/jpeg"
                val bos = ByteArrayOutputStream()
                bos.write(f.data[0].toInt())
                bos.write(mime.toByteArray(LATIN1)); bos.write(0)
                bos.write(f.data, 4, f.data.size - 4)
                out += Id3Frame("APIC", 0, bos.toByteArray())
            }
        }
        return out
    }

    fun textFrame(id: String, value: String, major: Int): Id3Frame {
        val bos = ByteArrayOutputStream()
        when {
            major == 4 -> { bos.write(3); bos.write(value.toByteArray(Charsets.UTF_8)) }
            LATIN1.newEncoder().canEncode(value) -> { bos.write(0); bos.write(value.toByteArray(LATIN1)) }
            else -> { bos.write(1); bos.write(0xFF); bos.write(0xFE); bos.write(value.toByteArray(Charsets.UTF_16LE)) }
        }
        return Id3Frame(id, 0, bos.toByteArray())
    }

    fun pictureFrame(image: ByteArray): Id3Frame {
        val png = image.size > 4 && image[0] == 0x89.toByte() && image[1] == 'P'.code.toByte()
        val bos = ByteArrayOutputStream()
        bos.write(0) // ISO-8859-1
        bos.write((if (png) "image/png" else "image/jpeg").toByteArray(LATIN1)); bos.write(0)
        bos.write(3) // couverture (recto)
        bos.write(0) // description vide
        bos.write(image)
        return Id3Frame("APIC", 0, bos.toByteArray())
    }

    /** Taille des trames sérialisées (sans en-tête de tag ni remplissage). */
    fun framesSize(tag: Id3Tag): Int = tag.frames.sumOf { 10 + it.data.size }

    /** Sérialise le tag ; il est complété par du remplissage jusqu'à [total] octets (en-tête compris). */
    fun serialize(tag: Id3Tag, total: Int): ByteArray {
        val bodySize = total - 10
        require(bodySize >= framesSize(tag)) { "Taille de tag insuffisante" }
        require(bodySize < (1 shl 28)) { "Tag trop grand" }
        val out = ByteArray(total)
        "ID3".toByteArray(LATIN1).copyInto(out, 0)
        out[3] = tag.major.toByte()
        out[4] = 0; out[5] = 0
        putSyncsafe(out, 6, bodySize)
        var p = 10
        for (f in tag.frames) {
            f.id.toByteArray(LATIN1).copyInto(out, p)
            if (tag.major == 4) putSyncsafe(out, p + 4, f.data.size) else putInt32(out, p + 4, f.data.size)
            out[p + 8] = (f.flags shr 8).toByte(); out[p + 9] = f.flags.toByte()
            f.data.copyInto(out, p + 10)
            p += 10 + f.data.size
        }
        return out
    }

    // ---------------------------------------------------------------- ID3v1

    fun isV1(last128: ByteArray) = last128.size == 128 &&
        last128[0] == 'T'.code.toByte() && last128[1] == 'A'.code.toByte() && last128[2] == 'G'.code.toByte()

    /** Met à jour titre, artiste, album et année d'un tag ID3v1 existant. */
    fun updateV1(old: ByteArray, edit: TagEdit): ByteArray {
        val out = old.copyOf()
        fun put(offset: Int, len: Int, value: String?) {
            if (value == null) return
            val bytes = value.map { c -> if (c.code < 256) c.code.toByte() else '?'.code.toByte() }
            for (i in 0 until len) out[offset + i] = if (i < bytes.size) bytes[i] else 0
        }
        put(3, 30, edit.title)
        put(33, 30, edit.artist)
        put(63, 30, edit.album)
        put(93, 4, edit.year?.take(4))
        if (edit.track != null && out[125].toInt() == 0) {
            // ID3v1.1 : numéro de piste dans le dernier octet du commentaire
            out[126] = (edit.track.substringBefore('/').trim().toIntOrNull() ?: 0).coerceIn(0, 255).toByte()
        }
        return out
    }

    // ---------------------------------------------------------------- outils binaires

    fun syncsafe(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0x7F) shl 21) or ((b[p + 1].toInt() and 0x7F) shl 14) or
            ((b[p + 2].toInt() and 0x7F) shl 7) or (b[p + 3].toInt() and 0x7F)

    private fun putSyncsafe(b: ByteArray, p: Int, v: Int) {
        b[p] = ((v shr 21) and 0x7F).toByte(); b[p + 1] = ((v shr 14) and 0x7F).toByte()
        b[p + 2] = ((v shr 7) and 0x7F).toByte(); b[p + 3] = (v and 0x7F).toByte()
    }

    private fun int32(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun int24(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 16) or ((b[p + 1].toInt() and 0xFF) shl 8) or (b[p + 2].toInt() and 0xFF)

    private fun putInt32(b: ByteArray, p: Int, v: Int) {
        b[p] = (v shr 24).toByte(); b[p + 1] = (v shr 16).toByte(); b[p + 2] = (v shr 8).toByte(); b[p + 3] = v.toByte()
    }

    /** Retire les 0x00 insérés après chaque 0xFF (désynchronisation). */
    fun deUnsync(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }
}

/** Genres ID3v1 numériques, écrits « (17) » par d'anciens logiciels. */
object Genres {
    private val LIST = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop",
        "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game",
        "Sound Clip", "Gospel", "Noise", "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative",
        "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial",
        "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40",
        "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave", "Psychadelic", "Rave",
        "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical",
        "Rock & Roll", "Hard Rock",
    )

    fun clean(raw: String): String {
        val s = raw.trim()
        val m = Regex("^\\((\\d+)\\)(.*)$").find(s)
        if (m != null) {
            val rest = m.groupValues[2].trim()
            return rest.ifEmpty { LIST.getOrElse(m.groupValues[1].toInt()) { "" } }
        }
        return s.toIntOrNull()?.let { LIST.getOrElse(it) { s } } ?: s
    }
}
