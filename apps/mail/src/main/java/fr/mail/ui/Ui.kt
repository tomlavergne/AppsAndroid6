package fr.mail.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fr.mail.App
import fr.suite.core.ui.Accent

/** Petits outils communs aux écrans. */
object Ui {
    /** Couleur d'accent de la suite, avant super.onCreate. */
    fun accent(a: Activity) = a.theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)

    /** Contenu sous les barres système et au-dessus du clavier (Android 15 dessine bord à bord). */
    fun insets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /** Message d'erreur lisible. */
    fun error(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "Pas de connexion à Internet"
        is java.net.SocketTimeoutException -> "Le serveur ne répond pas"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue"
    }
}
