package fr.carte.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Export d'un trajet au format GPX 1.1 (lu par toutes les apps de randonnée et de vélo). Kotlin pur, testé. */
object Gpx {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun time(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    fun write(name: String, points: List<Fix>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<gpx version="1.1" creator="Carte" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        append("  <trk>\n    <name>").append(esc(name)).append("</name>\n    <trkseg>\n")
        var prev: Fix? = null
        for (p in points) {
            val q = prev
            // Longue pause : nouveau segment, pour ne pas tracer de ligne droite par-dessus.
            if (q != null && (p.resumes || p.t - q.t > Geo.GAP_MS)) append("    </trkseg>\n    <trkseg>\n")
            append("      <trkpt lat=\"").append(Geo.plain(p.lat)).append("\" lon=\"").append(Geo.plain(p.lon)).append("\">")
            if (!p.alt.isNaN()) append("<ele>").append(String.format(Locale.US, "%.1f", p.alt)).append("</ele>")
            append("<time>").append(time(p.t)).append("</time></trkpt>\n")
            prev = p
        }
        append("    </trkseg>\n  </trk>\n</gpx>\n")
    }

    /** Nom de fichier sans caractères gênants. */
    fun fileName(name: String) = name.replace(Regex("""[\\/:*?"<>|]"""), "-").trim().ifEmpty { "trajet" } + ".gpx"
}
