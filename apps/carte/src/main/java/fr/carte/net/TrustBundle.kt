package fr.carte.net

import android.content.Context
import android.util.Log
import fr.carte.R
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 6 ne connaît pas les racines Let's Encrypt actuelles (ISRG Root X1 / X2),
 * utilisées par Photon et le serveur d’itinéraires (leurs nouvelles racines « Root YR / YE » sont signées par X1 / X2). On ajoute ces deux racines (embarquées
 * dans res/raw) au magasin système, pour toutes les HttpsURLConnection. Avant Android 10, la connexion passe
 * par Conscrypt pour avoir TLS 1.3.
 */
object TrustBundle {
    private const val TAG = "TrustBundle"

    /** Magasin de confiance système + racines ISRG, pour les clients qui ne passent pas par HttpsURLConnection (OkHttp). */
    var trustManager: X509TrustManager? = null
        private set
    var socketFactory: javax.net.ssl.SSLSocketFactory? = null
        private set

    fun install(context: Context) {
        try {
            val cf = CertificateFactory.getInstance("X.509")
            val extraStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).forEachIndexed { i, res ->
                context.resources.openRawResource(res).use {
                    extraStore.setCertificateEntry("isrg_$i", cf.generateCertificate(it))
                }
            }
            val system = trustManager(null)
            val extra = trustManager(extraStore)
            val composite = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                    system.checkClientTrusted(chain, authType)

                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    try {
                        system.checkServerTrusted(chain, authType)
                    } catch (e: CertificateException) {
                        extra.checkServerTrusted(chain, authType)
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> =
                    system.acceptedIssuers + extra.acceptedIssuers
            }
            // Avant Android 10, pas de TLS 1.3 dans le système : Conscrypt s'en charge (certains serveurs n'acceptent plus que lui).
            val tls = if (android.os.Build.VERSION.SDK_INT < 29) runCatching { SSLContext.getInstance("TLS", org.conscrypt.Conscrypt.newProvider()) }
                .onFailure { Log.w(TAG, "Conscrypt indisponible", it) }.getOrNull() else null
            val ssl = (tls ?: SSLContext.getInstance("TLS")).apply { init(null, arrayOf(composite), null) }
            HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
            trustManager = composite
            socketFactory = ssl.socketFactory
        } catch (e: Exception) {
            Log.w(TAG, "Impossible d'installer les racines ISRG", e)
        }
    }

    private fun trustManager(store: KeyStore?): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(store)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
