package fr.auth.ui

import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fr.auth.App
import fr.suite.core.ui.Accent

/**
 * Réglages communs aux écrans : couleur d'accent de la suite (avant super.onCreate), pas de capture
 * d'écran ni d'aperçu dans les apps récentes (les codes et les clés n'en sortent pas), marges système.
 */
object Screen {
    fun prepare(a: AppCompatActivity) {
        a.theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        a.window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun insets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
    }
}
