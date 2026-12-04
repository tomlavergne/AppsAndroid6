package fr.navigateur.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.navigateur.App
import fr.navigateur.BuildConfig
import fr.navigateur.data.Engines
import fr.navigateur.databinding.ActivitySettingsBinding
import fr.suite.core.ui.Accent
import org.mozilla.geckoview.StorageController

/** Réglages : moteur de recherche, bloqueur, cookies, effacement, à propos. Le thème est celui de la suite. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var b: ActivitySettingsBinding
    private val app get() = App.instance
    private val prefs get() = app.prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.engineRow.setOnClickListener { chooseEngine() }
        b.blocker.isChecked = prefs.blocker
        b.blockerRow.setOnClickListener {
            prefs.blocker = !prefs.blocker
            b.blocker.isChecked = prefs.blocker
            app.browser.applySettings()
        }
        b.cookies.isChecked = prefs.blockThirdPartyCookies
        b.cookiesRow.setOnClickListener {
            prefs.blockThirdPartyCookies = !prefs.blockThirdPartyCookies
            b.cookies.isChecked = prefs.blockThirdPartyCookies
            app.browser.applySettings()
        }
        b.clearRow.setOnClickListener { clear() }
        b.version.text = "Navigateur ${BuildConfig.VERSION_NAME} · moteur Gecko ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION}"
        b.licensesRow.setOnClickListener { licenses() }
        showEngine()
    }

    private fun showEngine() { b.engineValue.text = prefs.engine.name }

    private fun chooseEngine() {
        val all = Engines.all
        MaterialAlertDialogBuilder(this)
            .setTitle("Moteur de recherche")
            .setSingleChoiceItems(all.map { it.name }.toTypedArray(), all.indexOf(prefs.engine)) { d, i ->
                prefs.engine = all[i]
                showEngine()
                d.dismiss()
            }
            .show()
    }

    private fun clear() {
        val labels = arrayOf("Historique", "Cookies et données des sites", "Fichiers en cache", "Onglets ouverts")
        val checked = booleanArrayOf(true, true, true, false)
        MaterialAlertDialogBuilder(this)
            .setTitle("Effacer les données")
            .setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Effacer") { _, _ ->
                val browser = app.browser
                if (checked[0]) app.io { app.db.clearHistory(0) }
                var flags = 0L
                if (checked[1]) flags = flags or StorageController.ClearFlags.SITE_DATA
                if (checked[2]) flags = flags or StorageController.ClearFlags.ALL_CACHES
                if (flags != 0L) browser.runtime.storageController.clearData(flags)
                if (checked[3]) { browser.closeAll(true); browser.closeAll(false) }
                Toast.makeText(this, "Données effacées", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun licenses() {
        val items = arrayOf(
            "GeckoView (moteur de Firefox) — Mozilla Public License 2.0",
            "uBlock Origin — GNU GPL v3, par Raymond Hill",
            "Readability.js (mode lecture) — Apache License 2.0",
        )
        val links = arrayOf(
            "https://github.com/mozilla-firefox/firefox",
            "https://github.com/gorhill/uBlock",
            "https://github.com/mozilla/readability",
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Licences et code source")
            .setItems(items) { _, i ->
                app.browser.newTab(links[i])
                startActivity(Intent(this, BrowserActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            }
            .setPositiveButton("Fermer", null)
            .show()
    }
}
