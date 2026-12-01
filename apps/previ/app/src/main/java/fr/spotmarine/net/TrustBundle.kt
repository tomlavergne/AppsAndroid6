package fr.spotmarine.net

import android.content.Context
import android.util.Log
import fr.spotmarine.R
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
 * utilisées par Open-Meteo (les tuiles Esri ont une racine reconnue). On ajoute ces deux racines (embarquées
 * dans res/raw) au magasin système, pour toutes les HttpsURLConnection (y compris osmdroid).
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
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(composite), null) }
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
