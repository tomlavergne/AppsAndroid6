package fr.musique.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.musique.BuildConfig
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.databinding.FragmentSettingsBinding
import fr.musique.player.PlayerHub
import fr.musique.tags.PathMap
import androidx.activity.result.contract.ActivityResultContracts
import fr.musique.data.Backup
import fr.musique.ui.common.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.fillWidth
import fr.musique.ui.editor.OpenTree
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity
    private val themes = arrayOf("Sombre", "Clair", "Selon le système")

    private val pickTree = registerForActivityResult(OpenTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { vm.app.tagEditor.persist(uri) }
        renderGrants()
    }

    private val exportTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        val json = Backup.toJson(vm.userData.liked.value, vm.userData.playlists.value, System.currentTimeMillis())
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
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

    /** Résout les chemins sur ce téléphone, résume, puis fusionne si l'utilisateur confirme. */
    private fun confirmImport(d: Backup.Data) {
        val lib = vm.library.value ?: return
        val r = Backup.Resolver(lib.byPath.keys)
        var missing = 0
        fun map(paths: List<String>) = paths.mapNotNull { p -> r.resolve(p).also { if (it == null) missing++ } }
        val liked = map(d.liked).distinct()
        val playlists = d.playlists.map { (name, paths) -> name to map(paths) }
        val existing = vm.userData.playlists.value.map { it.name }.toSet()
        val replaced = playlists.count { it.first in existing }
        val msg = buildString {
            append(Fmt.count(playlists.size, "playlist", "playlists")).append(" et ")
            append(Fmt.count(liked.size, "titre liké", "titres likés")).append(".")
            if (replaced > 0) append("\n\n" + Fmt.count(replaced, "playlist du même nom sera remplacée", "playlists du même nom seront remplacées") + ".")
            if (missing > 0) append("\n\n" + Fmt.count(missing, "titre introuvable sur ce téléphone sera ignoré", "titres introuvables sur ce téléphone seront ignorés") + ".")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Importer la sauvegarde ?")
            .setMessage(msg)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Importer") { _, _ ->
                vm.userData.importBackup(liked, playlists) { main.snack("Sauvegarde importée") }
            }
            .show()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val prefs = vm.prefs
        b.back.setOnClickListener { parentFragmentManager.popBackStack() }

        b.themeValue.text = themes[prefs.theme]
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
            // Pastille de couleur devant chaque nom
            val items = Accent.all.map { a ->
                android.text.SpannableString("●  ${a.label}").apply {
                    setSpan(android.text.style.ForegroundColorSpan(ctx.getColor(a.color)), 0, 1, 0)
                    setSpan(android.text.style.RelativeSizeSpan(1.4f), 0, 1, 0)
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

        b.crossfade.fillWidth()
        b.crossfade.value = prefs.crossfadeSec.coerceIn(0, 12).toFloat()
        renderCrossfade(prefs.crossfadeSec)
        b.crossfade.addOnChangeListener { _, v, _ ->
            prefs.crossfadeSec = v.toInt()
            renderCrossfade(v.toInt())
        }

        b.normalize.isChecked = prefs.normalize
        b.normalize.setOnCheckedChangeListener { _, on ->
            prefs.normalize = on
            PlayerHub.service?.refreshNormalization()
        }

        b.rescan.setOnClickListener {
            vm.app.library.reload()
            main.snack("Bibliothèque actualisée")
        }
        b.clearHistory.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Effacer l'historique d'écoute ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ -> vm.userData.clearHistory() }
                .show()
        }
        b.exportBackup.setOnClickListener {
            val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.FRANCE).format(java.util.Date())
            runCatching { exportTo.launch("musique-sauvegarde-$date.json") }
        }
        b.importBackup.setOnClickListener {
            runCatching { importFrom.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
        b.addGrant.setOnClickListener { runCatching { pickTree.launch(null) } }
        b.version.text = "Musique ${BuildConfig.VERSION_NAME} · lecteur MP3 hors-ligne"
        renderGrants()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.library.collect { lib ->
                    b.libraryCount.text = lib?.let {
                        Fmt.count(it.tracks.size, "titre", "titres") + " · " +
                            Fmt.count(it.albums.size, "album", "albums") + " · " +
                            Fmt.count(it.artists.size, "artiste", "artistes")
                    } ?: "Chargement…"
                }
            }
        }
    }

    private fun renderCrossfade(sec: Int) {
        b.crossfadeValue.text = if (sec == 0) "Désactivé : enchaînement sans blanc" else "$sec s entre deux titres"
    }

    private fun renderGrants() {
        val box = b.grants
        box.removeAllViews()
        val grants = vm.app.tagEditor.grantedTrees()
        if (grants.isEmpty()) {
            box.addView(TextView(requireContext()).apply {
                text = "Aucun dossier autorisé pour l'instant."
                setTextAppearance(R.style.M_Secondary)
                setPadding(dp(20), dp(8), dp(20), dp(4))
            })
            return
        }
        grants.forEach { (docId, uri) ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(4), 0)
            }
            row.addView(TextView(requireContext()).apply {
                text = PathMap.label(docId)
                setTextAppearance(R.style.M_Primary)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
                setIconResource(R.drawable.ic_close)
                contentDescription = "Retirer l'autorisation"
                setOnClickListener {
                    vm.app.tagEditor.release(uri)
                    renderGrants()
                }
            })
            box.addView(row)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
