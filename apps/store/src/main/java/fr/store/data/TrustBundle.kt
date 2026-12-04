package fr.store.data

import android.content.Context
import android.os.Build
import android.util.Log
import fr.store.R
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Le catalogue (raw.githubusercontent.com) et les APK (release-assets.githubusercontent.com) ont des
 * certificats Let's Encrypt, signés par ISRG Root X1, inconnue d'Android avant 7.1. On ajoute les racines
 * ISRG X1 et X2 (res/raw) au magasin système, pour toutes les HttpsURLConnection de l'app.
 * Les racines du système restent vérifiées en premier ; rien n'est accepté sans chaîne valide.
 */
object TrustBundle {
    fun install(context: Context) {
        if (Build.VERSION.SDK_INT >= 25) return // ISRG Root X1 est dans le système depuis Android 7.1
        try {
            val cf = CertificateFactory.getInstance("X.509")
            val extraStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).forEachIndexed { i, res ->
                context.resources.openRawResource(res).use { extraStore.setCertificateEntry("isrg_$i", cf.generateCertificate(it)) }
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

                override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + extra.acceptedIssuers
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(composite), null) }
            HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
        } catch (e: Exception) {
            Log.w("TrustBundle", "Impossible d'installer les racines ISRG", e)
        }
    }

    private fun trustManager(store: KeyStore?): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(store)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
