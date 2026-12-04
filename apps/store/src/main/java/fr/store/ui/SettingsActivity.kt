package fr.store.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.store.App
import fr.store.BuildConfig
import fr.store.MainActivity
import fr.store.crash.Crashes
import fr.store.data.Catalog
import fr.store.data.Hash
import fr.store.databinding.ActivitySettingsBinding
import fr.store.install.Installer
import fr.store.owner.Owner
import fr.store.work.UpdateWorker
import fr.suite.core.ui.Accent
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {
    private lateinit var b: ActivitySettingsBinding
    private val app get() = App.instance
    private val prefs get() = app.prefs
    private val channels = arrayOf("Stable", "Bêta (versions en avance, moins testées)")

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

        showChannel()
        b.channel.setOnClickListener {
            val cur = if (prefs.channel == Catalog.BETA) 1 else 0
            MaterialAlertDialogBuilder(this).setTitle("Canal des mises à jour")
                .setSingleChoiceItems(channels, cur) { d, i ->
                    d.dismiss()
                    prefs.channel = if (i == 1) Catalog.BETA else Catalog.STABLE
                    showChannel(); app.recompute()
                }.show()
        }
        b.daily.isChecked = prefs.daily
        b.daily.setOnCheckedChangeListener { _, on -> prefs.daily = on; reschedule() }
        val privileged = Installer.privileged(this)
        b.autoInstall.isChecked = prefs.autoInstall
        b.autoInstall.isEnabled = privileged
        b.autoInstall.setOnCheckedChangeListener { _, on -> prefs.autoInstall = on }
        b.autoInstallInfo.text = if (privileged) "Les mises à jour s'installent seules quand le téléphone est en charge et en Wi-Fi."
        else "Possible seulement quand le Store est intégré au téléphone. Ici, chaque installation se confirme."
        b.wifiOnly.isChecked = prefs.wifiOnly
        b.wifiOnly.setOnCheckedChangeListener { _, on -> prefs.wifiOnly = on; reschedule() }
        b.install.setOnClickListener { if (!Installer.privileged(this)) runCatching { startActivity(Installer.allowIntent(this)) } }

        b.crash.isChecked = prefs.crashConsent
        b.crash.setOnCheckedChangeListener { v, on ->
            if (!on) { prefs.crashConsent = false; return@setOnCheckedChangeListener }
            MaterialAlertDialogBuilder(this).setTitle("Rapports de plantage")
                .setMessage(MainActivity.CONSENT)
                .setNegativeButton("Non merci") { _, _ -> v.isChecked = false }
                .setPositiveButton("Envoyer") { _, _ -> prefs.crashConsent = true; Crashes.scheduleUpload(this) }
                .setOnCancelListener { v.isChecked = false }
                .show()
        }
        b.reports.setOnClickListener { showReports() }

        showCatalog()
        b.catalog.setOnClickListener { editCatalog() }
        b.managed.setOnClickListener { leaveManaged() }

        val certs = Installer.ownCerts(this)
        b.aboutValue.text = "Version ${BuildConfig.VERSION_NAME}\nClé de la suite (SHA-256) :\n" +
            (certs.firstOrNull()?.let { Hash.fingerprint(it) } ?: "inconnue")
    }

    override fun onResume() {
        super.onResume()
        b.installValue.text = when {
            Installer.privileged(this) -> "Intégré au téléphone : installations sans confirmation"
            Installer.allowed(this) -> "Autorisée, chaque installation se confirme"
            else -> "Non autorisée : touche pour l'activer dans les réglages d'Android"
        }
        val managed = Owner.active(this)
        b.managedHeader.visibility = if (managed) View.VISIBLE else View.GONE
        b.managed.visibility = b.managedHeader.visibility
        val hidden = prefs.hiddenApps.size
        b.managedValue.text = "Le Store gère ce téléphone : mises à jour sans confirmation" +
            if (hidden > 0) ", $hidden app${if (hidden > 1) "s" else ""} cachée${if (hidden > 1) "s" else ""}" else ""
        val n = Crashes.list(this).size
        b.reportsValue.text = when (n) {
            0 -> "Aucun"
            1 -> "1 rapport sur ce téléphone"
            else -> "$n rapports sur ce téléphone"
        }
    }

    /** Retour à un Store ordinaire, sans effacer le téléphone : les apps cachées réapparaissent. */
    private fun leaveManaged() {
        MaterialAlertDialogBuilder(this).setTitle("Quitter le mode géré ?")
            .setMessage("Les apps cachées réapparaissent et chaque mise à jour devra se confirmer. Pour revenir au mode géré, il faudra repréparer le téléphone.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Quitter") { _, _ ->
                runCatching { Owner.release(this, prefs.hiddenApps) }
                    .onSuccess { prefs.hiddenApps = emptySet(); onResume() }
                    .onFailure { MaterialAlertDialogBuilder(this).setMessage("Impossible : ${it.message}").setPositiveButton("OK", null).show() }
            }.show()
    }

    private fun showChannel() {
        b.channelValue.text = if (prefs.channel == Catalog.BETA) "Bêta" else "Stable"
    }

    private fun showCatalog() {
        b.catalogValue.text = prefs.catalog + if (prefs.catalogUrl.isBlank()) " (par défaut)" else ""
    }

    private fun reschedule() = UpdateWorker.schedule(applicationContext)

    private fun editCatalog() {
        val input = EditText(this).apply {
            setText(prefs.catalog)
            inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this).setTitle("Adresse du catalogue")
            .setMessage("Fichier index.json, en https. À ne changer que sur indication.")
            .setView(box)
            .setNeutralButton("Par défaut") { _, _ -> prefs.catalogUrl = ""; showCatalog(); reload() }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val url = input.text.toString().trim()
                if (!url.startsWith("https://")) return@setPositiveButton
                prefs.catalogUrl = if (url == BuildConfig.CATALOG_URL) "" else url
                showCatalog(); reload()
            }.show()
    }

    private fun reload() {
        lifecycleScope.launch { app.refresh() }
    }

    private fun showReports() {
        val text = Crashes.text(this)
        if (text.isBlank()) return
        MaterialAlertDialogBuilder(this).setTitle("Rapports de plantage")
            .setMessage(text)
            .setNegativeButton("Effacer") { _, _ -> Crashes.clear(this); onResume() }
            .setNeutralButton("Fermer", null)
            .setPositiveButton("Partager") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Rapports de plantage")
                    .putExtra(Intent.EXTRA_TEXT, text)
                runCatching { startActivity(Intent.createChooser(send, "Partager les rapports")) }
            }.show()
    }
}
