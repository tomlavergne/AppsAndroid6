package fr.store

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.store.data.Entry
import fr.store.data.Resolver
import fr.store.databinding.ActivityMainBinding
import fr.store.databinding.ItemAppBinding
import fr.store.databinding.ItemSectionBinding
import fr.store.databinding.ItemUpdateAllBinding
import fr.store.install.Installer
import fr.store.notif.Notifier
import fr.store.ui.DetailActivity
import fr.store.ui.SettingsActivity
import fr.store.ui.Ui
import fr.suite.core.ui.Accent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Liste des apps de la suite : installer, mettre à jour, ouvrir. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val app get() = App.instance
    private val adapter = Adapter()

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.itemAnimator = null
        b.swipe.setColorSchemeColors(Accent.primary(this))
        b.swipe.setOnRefreshListener { refresh() }
        b.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        b.bannerButton.setOnClickListener { runCatching { startActivity(Installer.allowIntent(this)) } }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.entries, app.tasks, app.error, app.loading) { e, t, err, l -> Snapshot(e, t, err, l) }
                    .collect { show(it) }
            }
        }
        if (savedInstanceState == null) {
            refresh()
            firstRun()
        }
    }

    override fun onResume() {
        super.onResume()
        // Une app a pu être installée ou supprimée ailleurs.
        app.recompute()
        showBanner()
    }

    private fun refresh() {
        lifecycleScope.launch {
            app.refresh()
            Notifier.refreshUpdates(applicationContext)
        }
    }

    private data class Snapshot(val entries: List<Entry>, val tasks: Map<String, Task>, val error: String?, val loading: Boolean)

    private fun show(s: Snapshot) {
        b.swipe.isRefreshing = s.loading
        adapter.submit(s.entries, s.tasks)
        val last = app.prefs.lastCheck
        b.status.text = when {
            s.error != null && s.entries.isEmpty() -> null
            s.error != null -> "Hors ligne : catalogue du ${DateUtils.formatDateTime(this, last, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)}"
            last > 0 -> "Vérifié ${DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}"
            else -> null
        }
        b.status.visibility = if (b.status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        b.empty.visibility = if (s.entries.isEmpty() && !s.loading) View.VISIBLE else View.GONE
        b.empty.text = if (s.error != null) "Catalogue injoignable\n${s.error}\n\nTire vers le bas pour réessayer." else "Aucune app dans le catalogue"
    }

    private fun showBanner() {
        val allowed = Installer.allowed(this)
        b.banner.visibility = if (allowed) View.GONE else View.VISIBLE
        b.bannerText.text = if (Build.VERSION.SDK_INT >= 26)
            "Pour installer les apps de la suite, autorise le Store à installer des apps."
        else "Pour installer les apps de la suite, active « Sources inconnues » dans les réglages de sécurité d'Android."
    }

    /** Premier lancement : notifications (Android 13+), puis la question des rapports de plantage. */
    private fun firstRun() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (app.prefs.crashAsked) return
        app.prefs.crashAsked = true
        MaterialAlertDialogBuilder(this)
            .setTitle("Rapports de plantage")
            .setMessage(CONSENT)
            .setNegativeButton("Non merci", null)
            .setPositiveButton("Envoyer") { _, _ -> app.prefs.crashConsent = true }
            .show()
    }

    /** Lignes de la liste : bouton « Tout mettre à jour », titres des catégories, apps. */
    private sealed interface Row {
        object UpdateAll : Row
        data class Section(val title: String) : Row
        data class App(val entry: Entry) : Row
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()
        private var entries: List<Entry> = emptyList()
        private var tasks: Map<String, Task> = emptyMap()
        private var updates = 0

        fun submit(e: List<Entry>, t: Map<String, Task>) {
            entries = e; tasks = t; updates = Resolver.updates(e).size
            val sections = Resolver.sections(e, app.catalog?.categories.orEmpty())
            // Pas de titre si le catalogue n'a pas de catégories (tout tombe dans « Autres »).
            val titled = sections.any { it.first != Resolver.OTHERS }
            rows = buildList {
                if (updates > 1) add(Row.UpdateAll)
                sections.forEach { (title, list) ->
                    if (titled) add(Row.Section(title))
                    list.forEach { add(Row.App(it)) }
                }
            }
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = when (rows[position]) {
            Row.UpdateAll -> 0
            is Row.Section -> 2
            is Row.App -> 1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> object : RecyclerView.ViewHolder(ItemUpdateAllBinding.inflate(inf, parent, false).root) {}
                2 -> object : RecyclerView.ViewHolder(ItemSectionBinding.inflate(inf, parent, false).root) {}
                else -> object : RecyclerView.ViewHolder(ItemAppBinding.inflate(inf, parent, false).root) {}
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                Row.UpdateAll -> {
                    val h = ItemUpdateAllBinding.bind(holder.itemView)
                    val pending = Resolver.updates(entries)
                    h.updateAll.text = "Tout mettre à jour ($updates)"
                    h.updateAll.isEnabled = pending.any { !Ui.busy(tasks[it.pkg]) }
                    h.updateAll.setOnClickListener { Ui.install(this@MainActivity, pending) }
                }
                is Row.Section -> ItemSectionBinding.bind(holder.itemView).title.text = row.title
                is Row.App -> bindApp(ItemAppBinding.bind(holder.itemView), row.entry)
            }
        }

        private fun bindApp(h: ItemAppBinding, e: Entry) {
            val task = tasks[e.pkg]
            val ctx = this@MainActivity
            h.name.text = e.app.name
            h.summary.text = e.app.summary
            h.summary.visibility = if (e.app.summary.isBlank()) View.GONE else View.VISIBLE
            h.meta.text = Ui.meta(e, task)
            Ui.icon(ctx, e, h.icon, h.avatar)
            val label = Ui.label(Ui.action(ctx, e), task)
            h.action.visibility = if (label == null) View.GONE else View.VISIBLE
            h.action.text = label
            h.action.isEnabled = !Ui.busy(task)
            h.action.setOnClickListener { Ui.run(ctx, e) }
            Ui.progress(h.progress, task)
            h.root.setOnClickListener { startActivity(DetailActivity.intent(ctx, e.pkg)) }
        }
    }

    companion object {
        const val CONSENT = "Quand une app de la suite plante, un rapport technique peut être envoyé pour corriger le problème : " +
            "nom et version de l'app, modèle du téléphone, version d'Android et lignes de code en cause.\n\n" +
            "Il ne contient aucune donnée personnelle : ni contact, ni numéro, ni message. " +
            "Tu peux changer d'avis à tout moment dans les réglages du Store."
    }
}
