package fr.galerie.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.galerie.App
import fr.galerie.BuildConfig
import fr.galerie.data.Trash
import fr.galerie.databinding.ActivitySettingsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Réglages propres à la Galerie ; thème et couleur se règlent dans l'app Réglages de la suite. */
class SettingsActivity : BaseActivity() {
    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(b.root)
        b.back.setOnClickListener { finish() }
        b.columns.setOnClickListener {
            val options = arrayOf(3, 4, 5)
            MaterialAlertDialogBuilder(this).setTitle("Photos par ligne")
                .setSingleChoiceItems(options.map { it.toString() }.toTypedArray(), options.indexOf(app.prefs.columns)) { d, i ->
                    d.dismiss(); app.prefs.columns = options[i]; refresh()
                }.show()
        }
        b.trash.setOnClickListener { startActivity(Intent(this, TrashActivity::class.java)) }
        b.access.setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        }
        b.defaultApp.setOnClickListener {
            runCatching { startActivity(Intent(if (Build.VERSION.SDK_INT >= 24) Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS else Settings.ACTION_SETTINGS)) }
        }
        b.version.text = "Galerie ${BuildConfig.VERSION_NAME}"
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        b.columnsValue.text = app.prefs.columns.toString()
        b.accessValue.text = when {
            App.canWrite(this) -> "Autorisé"
            App.canRead(this) -> "Lecture seule : la corbeille et les retouches peuvent échouer"
            else -> "Refusé : touche pour l'autoriser dans les réglages d'Android"
        }
        val ctx = applicationContext
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { runCatching { Trash.list(ctx).size }.getOrDefault(0) }
            b.trashValue.text = when (n) {
                0 -> "Vide"
                1 -> "1 élément, supprimé au bout de 30 jours"
                else -> "$n éléments, supprimés au bout de 30 jours"
            }
        }
    }
}
