package fr.lecture.ui

import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.lecture.App
import fr.lecture.BuildConfig
import fr.lecture.MainActivity
import fr.lecture.R
import fr.lecture.data.Backup
import fr.lecture.databinding.FragmentSettingsBinding
import fr.lecture.reader.Keys
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsFragment : Fragment() {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val prefs get() = app.prefs
    private val main get() = requireActivity() as MainActivity
    private val themes = arrayOf("Sombre", "Clair", "Selon le système")

    private val exportTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = Backup.toJson(app.userData.exportAll(), System.currentTimeMillis())
                    requireContext().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
                }.isSuccess
            }
            main.snack(if (ok) "Sauvegarde exportée" else "Échec de l'export")
        }
    }

    private val importFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val text = requireContext().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                    Backup.fromJson(text)
                }
            }
            data.onSuccess(::confirmImport).onFailure {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Import impossible")
                    .setMessage(it.message ?: "Fichier illisible")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun confirmImport(saved: List<Backup.BookData>) {
        val marks = saved.sumOf { it.bookmarks.size }
        val notes = saved.sumOf { it.highlights.size }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Importer la sauvegarde ?")
            .setMessage(
                "${count(saved.size, "livre", "livres")}, ${count(marks, "marque-page", "marque-pages")} et " +
                    "${count(notes, "surlignage ou note", "surlignages ou notes")}.\n\n" +
                    "La position la plus récente de chaque livre est gardée ; rien n'est supprimé."
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Importer") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val r = withContext(Dispatchers.IO) { app.userData.importAll(saved) }
                    val missing = r.books - r.matched
                    main.snack(
                        "Sauvegarde importée" + if (missing > 0) " · ${count(missing, "livre pas encore trouvé", "livres pas encore trouvés")}" else ""
                    )
                }
            }
            .show()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {

        b.themeValue.text = themes[prefs.theme.coerceIn(0, 2)]
        b.theme.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Thème")
                .setSingleChoiceItems(themes, prefs.theme) { d, i ->
                    d.dismiss()
                    if (i != prefs.theme) {
                        prefs.theme = i
                        prefs.applyTheme()
                    }
                }
                .show()
        }

        val accent = Accent.of(prefs.accent)
        b.accentValue.text = accent.label
        b.accent.setOnClickListener {
            val ctx = requireContext()
            val items = Accent.all.map { a ->
                SpannableString("●  ${a.label}").apply {
                    setSpan(ForegroundColorSpan(ctx.getColor(a.color)), 0, 1, 0)
                    setSpan(RelativeSizeSpan(1.4f), 0, 1, 0)
                }
            }.toTypedArray<CharSequence>()
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Couleur d'accent")
                .setSingleChoiceItems(items, Accent.all.indexOf(accent)) { d, i ->
                    d.dismiss()
                    if (Accent.all[i].key != prefs.accent) {
                        prefs.accent = Accent.all[i].key
                        requireActivity().recreate()
                    }
                }
                .show()
        }

        b.addFolder.setOnClickListener { main.chooseFolder() }
        b.rescan.setOnClickListener { main.rescan() }
        b.hidden.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                withContext(Dispatchers.IO) { app.userData.unhideAll(); app.userData.reload() }
                main.snack("Livres réaffichés")
            }
        }
        renderFolders()

        b.screenOn.isChecked = prefs.keepScreenOn
        b.screenOn.setOnCheckedChangeListener { _, on -> prefs.keepScreenOn = on }
        b.volumeKeys.isChecked = prefs.volumeKeys
        b.volumeKeys.setOnCheckedChangeListener { _, on -> prefs.volumeKeys = on }
        b.learnKey.setOnClickListener { learnKey() }
        renderKeys()

        b.exportBackup.setOnClickListener {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
            runCatching { exportTo.launch("lecture-sauvegarde-$date.json") }
        }
        b.importBackup.setOnClickListener {
            runCatching { importFrom.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
        b.version.text = "Lecture ${BuildConfig.VERSION_NAME} · lecteur EPUB hors-ligne\n" +
            "Police Literata : SIL Open Font License 1.1"

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { app.userData.books.collect { renderCounts() } }
                launch { app.library.scanning.collect { renderCounts() } }
            }
        }
    }

    private fun renderCounts() {
        val books = app.userData.books.value.orEmpty()
        val visible = books.count { it.visible }
        val unreadable = app.library.unreadable.size
        b.libraryCount.text = when {
            app.library.scanning.value -> "Recherche des livres…"
            else -> count(visible, "livre", "livres") + if (unreadable > 0) " · ${count(unreadable, "fichier illisible", "fichiers illisibles")}" else ""
        }
        val hidden = books.count { it.present && it.hidden }
        b.hidden.visibility = if (hidden > 0) View.VISIBLE else View.GONE
        b.hiddenValue.text = count(hidden, "livre masqué", "livres masqués") + " · toucher pour les réafficher"
    }

    fun renderFolders() {
        val box = _b?.folders ?: return
        box.removeAllViews()
        val folders = prefs.folders
        if (folders.isEmpty()) {
            box.addView(TextView(requireContext()).apply {
                text = "Aucun dossier pour l'instant."
                setTextAppearance(R.style.L_Secondary)
                setPadding(dp(20), dp(8), dp(20), dp(4))
            })
            return
        }
        folders.forEach { tree ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(4), 0)
            }
            row.addView(TextView(requireContext()).apply {
                text = app.library.folderLabel(tree)
                setTextAppearance(R.style.L_Primary)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
                setIconResource(R.drawable.ic_close)
                contentDescription = "Retirer ce dossier"
                setOnClickListener {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Retirer ce dossier ?")
                        .setMessage("Ses livres disparaîtront de la bibliothèque. Les positions, marque-pages et notes sont conservés.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Retirer") { _, _ ->
                            app.library.removeFolder(tree)
                            renderFolders()
                            main.rescan()
                        }
                        .show()
                }
            })
            box.addView(row)
        }
    }

    // ---------------------------------------------------------------- touche programmable

    private fun renderKeys() {
        val next = prefs.keysNext.map { Keys.label(it) }
        val prev = prefs.keysPrev.map { Keys.label(it) }
        b.keysValue.text = when {
            next.isEmpty() && prev.isEmpty() -> "Aucune. Touche ici, puis appuie sur la touche du téléphone à utiliser (par exemple sa touche programmable)."
            else -> listOfNotNull(
                next.takeIf { it.isNotEmpty() }?.let { "Suivante : ${it.joinToString(", ")}" },
                prev.takeIf { it.isNotEmpty() }?.let { "Précédente : ${it.joinToString(", ")}" },
            ).joinToString(" · ")
        }
    }

    /**
     * Attend l'appui sur une touche puis demande son rôle. Une touche qu'Android garde pour lui
     * (accueil, ou une touche réservée par le fabricant) n'arrive jamais ici : on le dit clairement.
     */
    private fun learnKey() {
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Appuie sur la touche")
            .setMessage(
                "Appuie maintenant sur la touche à utiliser pour tourner les pages.\n\n" +
                    "Si rien ne se passe, Android ne transmet pas cette touche aux applications. Sur certains téléphones, " +
                    "il faut d'abord la libérer dans les paramètres du système (touche programmable : « aucune action »)."
            )
            .setNegativeButton("Annuler", null)
            .setNeutralButton("Tout effacer") { _, _ ->
                prefs.keysNext = emptySet()
                prefs.keysPrev = emptySet()
                renderKeys()
            }
            .create()
        dialog.setOnKeyListener { d, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME) return@setOnKeyListener false
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                d.dismiss()
                assignKey(code)
            }
            true
        }
        dialog.show()
    }

    private fun assignKey(code: Int) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Touche « ${Keys.label(code)} »")
            .setItems(arrayOf("Page suivante", "Page précédente")) { _, i ->
                if (i == 0) {
                    prefs.keysNext = prefs.keysNext + code
                    prefs.keysPrev = prefs.keysPrev - code
                } else {
                    prefs.keysPrev = prefs.keysPrev + code
                    prefs.keysNext = prefs.keysNext - code
                }
                renderKeys()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun count(n: Int, one: String, many: String) = "$n ${if (n > 1) many else one}"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
