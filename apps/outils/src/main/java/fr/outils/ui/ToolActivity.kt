package fr.outils.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.outils.App
import fr.outils.databinding.ActivityToolBinding
import fr.suite.core.ui.Accent

/** Base des écrans d'outils : en-tête avec retour, grande valeur, zone de l'outil, commandes en bas. */
abstract class ToolActivity : AppCompatActivity() {
    protected lateinit var b: ActivityToolBinding
    protected val prefs get() = App.instance.prefs
    protected val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityToolBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
    }

    protected fun content(v: View) {
        b.content.removeAllViews()
        b.content.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    protected fun value(text: CharSequence) { b.value.isVisible = true; b.value.text = text }
    protected fun sub(text: CharSequence) { b.sub.isVisible = text.isNotEmpty(); b.sub.text = text }

    /** Bouton large ajouté en bas. */
    protected fun footerButton(label: String, tonal: Boolean = true, click: (MaterialButton) -> Unit): MaterialButton {
        val btn = MaterialButton(this, null, if (tonal) com.google.android.material.R.attr.materialButtonTonalStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle)
        btn.text = label
        btn.setOnClickListener { click(btn) }
        b.footer.addView(btn, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        return btn
    }

    protected fun footerText(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.gravity = android.view.Gravity.CENTER
        t.setTextColor(getColor(fr.suite.core.ui.R.color.muted))
        t.setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
        b.footer.addView(t)
        return t
    }

    protected fun granted(perm: String) = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    /** Message sur l'outil (capteur absent, autorisation refusée…), avec un bouton éventuel. */
    protected fun message(text: String, button: String? = null, click: (() -> Unit)? = null) {
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding((32 * dp).toInt(), 0, (32 * dp).toInt(), 0)
        }
        box.addView(TextView(this).apply {
            this.text = text
            gravity = android.view.Gravity.CENTER
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
            setTextColor(getColor(fr.suite.core.ui.R.color.on_bg))
        })
        if (button != null && click != null) box.addView(MaterialButton(this).apply {
            this.text = button
            setOnClickListener { click() }
        }, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (24 * dp).toInt() })
        content(box)
    }

    protected fun openAppSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    protected fun info(title: String, text: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }
}
