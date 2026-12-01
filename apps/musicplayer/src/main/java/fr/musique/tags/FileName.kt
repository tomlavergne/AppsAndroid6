package fr.musique.tags

/** Déduit artiste et titre d'un nom de fichier « Artiste - Titre.mp3 » (numéro de piste éventuel ignoré). */
object FileName {
    data class Parsed(val artist: String?, val title: String, val track: String?)

    fun parse(path: String): Parsed {
        var name = path.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim()
        var track: String? = null
        // « 03 - », « 3. », « 03) » ou « 03 » (zéro initial) : pas « 50 Cent - … »
        Regex("^(\\d{1,3})\\s*[-.)]\\s*(.+)$|^(0\\d{1,2})\\s+(.+)$").find(name)?.let { m ->
            val num = m.groupValues[1].ifEmpty { m.groupValues[3] }
            val rest = m.groupValues[2].ifEmpty { m.groupValues[4] }
            track = num.trimStart('0').ifEmpty { "0" }
            name = rest.trim()
        }
        val parts = name.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            Parsed(parts[0].trim(), parts[1].trim(), track)
        } else {
            Parsed(null, name, track)
        }
    }
}
