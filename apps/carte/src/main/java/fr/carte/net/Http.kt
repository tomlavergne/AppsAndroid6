package fr.carte.net

import fr.carte.data.Online
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Requêtes GET vers les services de la carte (à appeler hors du fil principal). Par OkHttp et non
 * HttpURLConnection : celle d'Android 6 n'autorise que TLS 1.0 à 1.2, alors que le serveur
 * d'itinéraires n'accepte plus que TLS 1.3 (fourni par Conscrypt, voir [TrustBundle]).
 */
object Http {
    class Failure(message: String) : IOException(message)

    private val client by lazy {
        val b = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
        val tm = TrustBundle.trustManager
        val sf = TrustBundle.socketFactory
        if (tm != null && sf != null) b.sslSocketFactory(sf, tm)
        b.build()
    }

    fun get(url: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", Online.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val code = resp.code
            if (code == 429) throw Failure("Le service est très demandé. Réessaie dans un instant.")
            // OSRM répond 400 avec un JSON « NoRoute » : on le lit quand même.
            val body = resp.body?.string() ?: throw Failure("Le service ne répond pas ($code).")
            if (code !in 200..299 && !body.trimStart().startsWith("{")) throw Failure("Le service ne répond pas ($code).")
            return body
        }
    }
}
