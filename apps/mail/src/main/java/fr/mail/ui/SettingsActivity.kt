package fr.mail.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import fr.mail.App
import fr.mail.R
import fr.mail.data.Account
import fr.mail.databinding.ActivitySettingsBinding
import fr.mail.sync.Notifier
import fr.mail.sync.Work
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Comptes, relève, notifications, délai d'annulation, images, hors ligne. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var b: ActivitySettingsBinding
    private val prefs get() = App.instance.prefs
    private var accounts: List<Account> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.accent(this)
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        Ui.insets(b.root)
        b.back.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            accounts = withContext(Dispatchers.IO) { App.instance.db.accounts() }
            render()
        }
    }

    private fun render() {
        b.list.removeAllViews()
        header("Comptes")
        for (a in accounts) row(a.name.ifBlank { a.email }, if (a.name.isBlank()) "Modifier ou retirer" else a.email)
            .setOnClickListener { startActivity(AccountActivity.edit(this, a.id)) }
        row("Ajouter un compte", "Adresse et mot de passe, ou connexion Google / Microsoft")
            .setOnClickListener { startActivity(Intent(this, AccountActivity::class.java)) }

        header("Relève")
        val intervals = listOf(15, 30, 60, 0)
        choice(
            "Nouveaux messages", listOf("Toutes les 15 min", "Toutes les 30 min", "Toutes les heures", "Manuelle (à l'ouverture)"),
            intervals.indexOf(prefs.interval).coerceAtLeast(0),
        ) { prefs.interval = intervals[it]; lifecycleScope.launch(Dispatchers.IO) { Work.schedulePeriodic() } }
        toggle("Notifications", "Un nouveau message dans une boîte de réception.", prefs.notify) {
            prefs.notify = it
            if (!it) Notifier.cancelAll(this)
        }
        val days = listOf(7, 30, 90)
        choice(
            "Hors ligne", listOf("7 derniers jours", "30 derniers jours", "90 derniers jours"),
            days.indexOf(prefs.offlineDays).coerceAtLeast(1),
        ) { prefs.offlineDays = days[it] }

        header("Envoi et lecture")
        val delays = listOf(0, 5, 10, 20, 30)
        choice(
            "Annuler l'envoi", listOf("Désactivé", "5 secondes", "10 secondes", "20 secondes", "30 secondes"),
            delays.indexOf(prefs.undoDelay).coerceAtLeast(0),
        ) { prefs.undoDelay = delays[it] }
        choice(
            "Images distantes", listOf("Demander pour chaque message", "Toujours afficher"),
            if (prefs.imagesAlways) 1 else 0,
        ) { prefs.imagesAlways = it == 1 }
        note("Les images distantes permettent à l'expéditeur de savoir quand tu ouvres le message : elles sont bloquées tant que tu ne les demandes pas.")
    }

    private val dp get() = resources.displayMetrics.density

    private fun header(text: String) {
        b.list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
            setPadding((20 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        })
    }

    private fun row(title: String, value: String): LinearLayout {
        val row = LinearLayout(this, null, 0, R.style.L_Row)
        row.addView(TextView(this).apply { text = title; setTextAppearance(R.style.L_Primary) })
        row.addView(TextView(this).apply { text = value; setTextAppearance(R.style.L_Secondary) })
        b.list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun choice(title: String, options: List<String>, current: Int, set: (Int) -> Unit) {
        row(title, options[current]).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(options.toTypedArray(), current) { d, which -> set(which); d.dismiss(); render() }
                .setNegativeButton("Annuler", null)
                .show()
        }
    }

    private fun toggle(title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) {
        val row = LinearLayout(this, null, 0, R.style.L_Row).apply { orientation = LinearLayout.HORIZONTAL }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title; setTextAppearance(R.style.L_Primary) })
        texts.addView(TextView(this).apply { text = sub; setTextAppearance(R.style.L_Secondary) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = MaterialSwitch(this).apply { isChecked = on; contentDescription = title; gravity = Gravity.CENTER_VERTICAL }
        sw.setOnCheckedChangeListener { _, v -> set(v) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        b.list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun note(text: String) {
        b.list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(R.style.L_Secondary)
            setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), 0)
        })
    }
}
