package fr.store.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.store.App
import fr.store.Task
import fr.store.data.Catalog
import fr.store.data.Entry
import fr.store.data.Hash
import fr.store.databinding.ActivityDetailBinding
import fr.store.install.Installer
import fr.suite.core.ui.Accent
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Fiche d'une app : description, nouveautés, versions, actions. */
class DetailActivity : AppCompatActivity() {
    private lateinit var b: ActivityDetailBinding
    private val app get() = App.instance
    private lateinit var pkg: String

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        b = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.entries, app.tasks) { e, t -> e.firstOrNull { it.pkg == pkg } to t[pkg] }
                    .collect { (e, t) -> if (e == null) finish() else show(e, t) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.recompute()
    }

    private fun show(e: Entry, task: Task?) {
        b.name.text = e.app.name
        b.summary.text = e.app.summary
        b.meta.text = Ui.meta(e, task)
        Ui.icon(this, e, b.icon, b.avatar)
        val label = Ui.label(Ui.action(this, e), task)
        b.action.visibility = if (label == null) View.INVISIBLE else View.VISIBLE
        b.action.text = label
        b.action.isEnabled = !Ui.busy(task)
        b.action.setOnClickListener { Ui.run(this, e) }
        // Ni le Store lui-même, ni les apps indispensables (Réglages) ne se désinstallent.
        b.uninstall.visibility = if (e.installed != null && e.pkg != packageName && e.app.removable) View.VISIBLE else View.INVISIBLE
        b.uninstall.isEnabled = !Ui.busy(task)
        b.uninstall.setOnClickListener { confirmUninstall(e) }
        Ui.progress(b.progress, task)

        val shown = e.best ?: e.installedRelease
        val changes = shown?.changes.orEmpty()
        b.changes.text = changes.joinToString("\n") { "• $it" }
        b.changes.visibility = if (changes.isEmpty()) View.GONE else View.VISIBLE
        b.changesHeader.visibility = b.changes.visibility
        b.description.text = e.app.description
        b.description.visibility = if (e.app.description.isBlank()) View.GONE else View.VISIBLE
        b.descriptionHeader.visibility = b.description.visibility

        b.info.text = buildList {
            add("Version installée : " + (e.installedName?.let { "v$it" } ?: "aucune"))
            e.best?.let { r ->
                add("Version disponible : v${r.versionName}" + if (r.channel == Catalog.BETA) " (bêta)" else "")
                Hash.size(r.size).takeIf { it.isNotEmpty() }?.let { add("Taille : $it") }
                if (r.date.isNotBlank()) add("Publiée le : ${r.date}")
            }
            add("Paquet : ${e.pkg}")
        }.joinToString("\n")
    }

    private fun confirmUninstall(e: Entry) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Désinstaller ${e.app.name} ?")
            .setMessage("Les données de l'app sur ce téléphone seront supprimées.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Désinstaller") { _, _ -> Installer.uninstall(this, e.pkg) }
            .show()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        fun intent(ctx: Context, pkg: String) = Intent(ctx, DetailActivity::class.java).putExtra(EXTRA_PKG, pkg)
    }
}
