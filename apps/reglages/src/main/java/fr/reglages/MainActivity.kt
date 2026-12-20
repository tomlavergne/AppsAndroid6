package fr.reglages

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.reglages.data.Suite
import fr.reglages.data.SuiteApp
import fr.reglages.data.SystemTheme
import fr.reglages.databinding.ActivityMainBinding
import fr.reglages.databinding.ItemRowBinding
import fr.reglages.ui.ThemePickerActivity
import fr.suite.core.ui.Accent
import fr.suite.core.ui.SuiteTheme

/** Réglages de la suite : thème et couleur communs, apps par défaut, notifications, mises à jour. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val store get() = App.instance.theme
    private var shown: SuiteTheme.Values? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(store.values.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        if (SystemTheme.available()) {
            // Android épuré : un seul choix pour la suite et le téléphone (comme la tuile du volet).
            val picker = { startActivity(Intent(this, ThemePickerActivity::class.java)) }
            b.theme.setOnClickListener { picker() }
            b.accent.setOnClickListener { picker() }
            SystemTheme.publishTile(this)
        } else {
            b.theme.setOnClickListener { chooseTheme() }
            b.accent.setOnClickListener { chooseAccent() }
        }
        b.sms.setOnClickListener { changeSms() }
        b.phone.setOnClickListener { changeDialer() }
        b.home.setOnClickListener { open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        b.browser.setOnClickListener { changeBrowser() }
        b.store.setOnClickListener {
            open(Intent().setClassName(Suite.STORE, "fr.store.ui.SettingsActivity"))
        }
        b.android.setOnClickListener { open(Intent(Settings.ACTION_SETTINGS)) }
        b.androidValue.text = "Wi-Fi, Bluetooth, son, affichage, batterie, stockage, sécurité…"
    }

    override fun onResume() {
        super.onResume()
        // Couleur changée depuis le sélecteur du volet : l'écran se redessine avec la nouvelle.
        if (shown != null && shown != store.values) return SuiteTheme.applyMode(this).also { recreate() }
        shown = store.values
        refresh()
    }

    // --- Apparence ---

    private fun chooseTheme() {
        MaterialAlertDialogBuilder(this).setTitle("Thème de la suite")
            .setSingleChoiceItems(SuiteTheme.MODES, store.values.mode) { d, i ->
                d.dismiss()
                if (i == store.values.mode) return@setSingleChoiceItems
                store.setMode(i)
                SuiteTheme.applyMode(this) // recrée l'écran en clair ou en sombre
                refresh()
            }.show()
    }

    private fun chooseAccent() {
        val items = Accent.all.map { a ->
            SpannableString("●  ${a.label}").apply {
                setSpan(ForegroundColorSpan(getColor(a.color)), 0, 1, 0)
                setSpan(RelativeSizeSpan(1.4f), 0, 1, 0)
            }
        }.toTypedArray<CharSequence>()
        val current = Accent.all.indexOfFirst { it.key == store.values.accent }
        MaterialAlertDialogBuilder(this).setTitle("Couleur de la suite")
            .setSingleChoiceItems(items, current) { d, i ->
                d.dismiss()
                if (Accent.all[i].key == store.values.accent) return@setSingleChoiceItems
                store.setAccent(Accent.all[i].key)
                recreate()
            }.show()
    }

    // --- Apps par défaut ---

    private fun installed(pkg: String) = runCatching { packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun label(pkg: String?): String? = pkg?.let {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull()
    }

    private fun currentSms(): String? = runCatching { Telephony.Sms.getDefaultSmsPackage(this) }.getOrNull()

    private fun currentDialer(): String? =
        runCatching { getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()

    private fun currentHome(): String? {
        val r = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        // « android » : le sélecteur, donc pas d'app d'accueil par défaut.
        return r?.activityInfo?.packageName?.takeIf { it != "android" }
    }

    /** Navigateur qui ouvre les liens sans demander ; null si Android propose le choix. */
    private fun currentBrowser(): String? {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://exemple.fr")).addCategory(Intent.CATEGORY_BROWSABLE)
        val r = packageManager.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName?.takeIf { it != "android" }
    }

    private fun summary(current: String?, pkg: String) =
        Suite.defaultSummary(current, label(current), SuiteApp(pkg, Suite.name(pkg)!!))

    /** Android 10+ : on ne peut demander un rôle que pour soi-même, d'où l'écran des apps par défaut. */
    private fun defaultAppsScreen() = open(
        Intent(if (Build.VERSION.SDK_INT >= 24) Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS else Settings.ACTION_SETTINGS),
    )

    private fun changeSms() {
        if (currentSms() == Suite.MESSAGES) return toast("Messages est déjà l'app de SMS")
        if (Build.VERSION.SDK_INT >= 29) return defaultAppsScreen()
        open(Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, Suite.MESSAGES))
    }

    private fun changeDialer() {
        if (currentDialer() == Suite.PHONE) return toast("Téléphone est déjà l'app d'appel")
        if (Build.VERSION.SDK_INT >= 29) return defaultAppsScreen()
        open(Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, Suite.PHONE))
    }

    /**
     * Android 7+ : écran des apps par défaut (une app ne peut demander le rôle de navigateur que pour elle-même).
     * Android 6 : pas d'écran direct, le choix se fait au premier lien ouvert ou dans les réglages des applis.
     */
    private fun changeBrowser() {
        if (currentBrowser() == Suite.BROWSER) return toast("Navigateur est déjà le navigateur par défaut")
        if (Build.VERSION.SDK_INT >= 24) return defaultAppsScreen()
        MaterialAlertDialogBuilder(this).setTitle("Navigateur par défaut")
            .setMessage(
                "Sur ce téléphone, le choix se fait à l'ouverture d'un lien : choisis Navigateur puis « Toujours ».\n\n" +
                    "Il peut aussi se changer dans Réglages Android › Applis › ⚙ › Application de navigateur.",
            )
            .setPositiveButton("Réglages des applis") { _, _ -> open(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) }
            .setNegativeButton("Fermer", null)
            .show()
    }

    // --- Affichage ---

    private fun refresh() {
        val v = store.values
        b.themeValue.text = SuiteTheme.MODES[v.mode]
        b.accentValue.text = Accent.of(v.accent).label

        val sms = installed(Suite.MESSAGES)
        val phone = installed(Suite.PHONE)
        val home = installed(Suite.LAUNCHER)
        val browser = installed(Suite.BROWSER)
        b.sms.visibility = if (sms) View.VISIBLE else View.GONE
        b.phone.visibility = if (phone) View.VISIBLE else View.GONE
        b.home.visibility = if (home) View.VISIBLE else View.GONE
        b.browser.visibility = if (browser) View.VISIBLE else View.GONE
        b.defaultsHeader.visibility = if (sms || phone || home || browser) View.VISIBLE else View.GONE
        if (sms) b.smsValue.text = summary(currentSms(), Suite.MESSAGES)
        if (phone) b.phoneValue.text = summary(currentDialer(), Suite.PHONE)
        if (home) b.homeValue.text = summary(currentHome(), Suite.LAUNCHER)
        if (browser) b.browserValue.text = summary(currentBrowser(), Suite.BROWSER)

        // Notifications de chaque app de la suite installée.
        b.notifList.removeAllViews()
        val withNotifs = Suite.apps.filter { it.pkg != Suite.SELF && it.pkg != Suite.LAUNCHER && installed(it.pkg) }
        withNotifs.forEach { a ->
            val r = ItemRowBinding.inflate(layoutInflater, b.notifList, true)
            r.rowTitle.text = a.name
            r.rowSummary.text = "Notifications de ${a.name}"
            r.root.setOnClickListener { open(notificationSettings(a.pkg)) }
        }
        b.notifHeader.visibility = if (withNotifs.isEmpty()) View.GONE else View.VISIBLE

        val hasStore = installed(Suite.STORE)
        b.store.visibility = if (hasStore) View.VISIBLE else View.GONE
        b.storeHeader.visibility = b.store.visibility
        b.storeValue.text = "Canal, vérification quotidienne, rapports de plantage"

        b.about.text = buildString {
            append("Réglages ${BuildConfig.VERSION_NAME}\n\nApps de la suite installées :")
            Suite.apps.forEach { a ->
                val info = runCatching { packageManager.getPackageInfo(a.pkg, 0) }.getOrNull() ?: return@forEach
                append("\n• ${a.name} ${info.versionName}")
            }
        }
    }

    private fun notificationSettings(pkg: String): Intent =
        if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    private fun open(i: Intent) {
        runCatching { startActivity(i) }.onFailure { toast("Écran indisponible sur ce téléphone") }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
