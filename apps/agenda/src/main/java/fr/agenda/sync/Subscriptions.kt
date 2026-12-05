package fr.agenda.sync

import android.content.Context
import fr.agenda.data.Cal
import fr.agenda.data.CalInfo
import fr.agenda.data.Ics
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Abonnements iCal : agendas en lecture seule, remplis depuis une adresse https (ou webcal). */
object Subscriptions {
    private const val MAX_BYTES = 10 * 1024 * 1024

    /** « webcal://… » → « https://… » ; null si l'adresse n'est pas utilisable. */
    fun normalize(input: String): String? {
        val t = input.trim()
        val u = when {
            t.startsWith("webcals://", true) -> "https://" + t.substring(10)
            t.startsWith("webcal://", true) -> "https://" + t.substring(9)
            t.startsWith("https://", true) -> t
            t.startsWith("http://", true) -> t
            '.' in t && ' ' !in t -> "https://$t"
            else -> return null
        }
        return runCatching { URL(u); u }.getOrNull()
    }

    /** Télécharge le fichier .ics (bloquant). */
    fun fetch(url: String): String {
        var current = url
        repeat(5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Agenda (Android)")
            c.setRequestProperty("Accept", "text/calendar, */*")
            try {
                when (val code = c.responseCode) {
                    in 300..399 -> {
                        current = URL(URL(current), c.getHeaderField("Location") ?: throw IOException("Redirection sans adresse")).toString()
                        return@repeat
                    }
                    !in 200..299 -> throw IOException("Erreur du serveur ($code)")
                }
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) throw IOException("Agenda trop volumineux")
                    }
                }
                return out.toString("UTF-8")
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Trop de redirections")
    }

    /** Vérifie l'adresse, crée l'agenda et le remplit. Renvoie le nombre d'événements. */
    fun subscribe(ctx: Context, url: String, name: String, color: Int): Int {
        val events = Ics.parse(fetch(url))
        val id = Cal.create(ctx, name, color, url)
        Cal.replace(ctx, id, events)
        Cal.syncState(ctx, id, true, "")
        return events.size
    }

    /** Met à jour un abonnement ; l'erreur éventuelle est gardée pour l'écran des agendas. */
    fun refresh(ctx: Context, cal: CalInfo): Boolean = try {
        val events = Ics.parse(fetch(cal.url))
        Cal.replace(ctx, cal.id, events)
        Cal.syncState(ctx, cal.id, true, "")
        true
    } catch (e: Exception) {
        Cal.syncState(ctx, cal.id, false, message(e))
        false
    }

    fun refreshAll(ctx: Context) {
        if (!Cal.granted(ctx)) return
        Cal.calendars(ctx).filter { it.subscription }.forEach { refresh(ctx, it) }
    }

    fun message(e: Exception): String = when (e) {
        is Ics.Invalid -> e.message ?: "Fichier illisible"
        is java.net.UnknownHostException -> "Adresse introuvable (ou pas de connexion)"
        is javax.net.ssl.SSLException -> "Connexion sécurisée impossible"
        is java.net.SocketTimeoutException -> "Le serveur ne répond pas"
        is IOException -> e.message ?: "Erreur réseau"
        else -> "Erreur : ${e.javaClass.simpleName}"
    }
}
