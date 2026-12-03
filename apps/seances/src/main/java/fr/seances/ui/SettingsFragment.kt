package fr.seances.ui

import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.BuildConfig
import fr.seances.MainActivity
import fr.seances.data.Backup
import fr.seances.databinding.FragmentSettingsBinding
import fr.seances.stats.Fmt
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val prefs get() = app.prefs
    private val main get() = requireActivity() as MainActivity
    private val themes = arrayOf("Sombre", "Clair", "Selon le système")
    private val steps = listOf(2.5, 1.25, 1.0, 0.5)

    private val exportTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = Backup.toJson(app.store.export(), System.currentTimeMillis())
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
                    Backup.fromJson(requireContext().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
                }
            }
            data.onSuccess { d ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Remplacer les données ?")
                    .setMessage(
                        "La sauvegarde contient " + Fmt.count(d.workouts.size, "séance", "séances") + ", " +
                            Fmt.count(d.routines.size, "programme", "programmes") + " et " +
                            Fmt.count(d.exercises.size, "exercice", "exercices") + ".\n\nLes données actuelles de l'app seront effacées."
                    )
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Remplacer") { _, _ ->
                        viewLifecycleOwner.lifecycleScope.launch {
                            withContext(Dispatchers.IO) { app.store.replaceAll(d) }
                            main.snack("Sauvegarde importée")
                        }
                    }
                    .show()
            }.onFailure {
                MaterialAlertDialogBuilder(requireContext()).setTitle("Import impossible")
                    .setMessage(it.message ?: "Fichier illisible").setPositiveButton("OK", null).show()
            }
        }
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
                    if (i != prefs.theme) { prefs.theme = i; prefs.applyTheme() }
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
                    if (Accent.all[i].key != prefs.accent) { prefs.accent = Accent.all[i].key; requireActivity().recreate() }
                }
                .show()
        }

        b.rest.value = (prefs.defaultRest / 15 * 15).coerceIn(15, 300).toFloat()
        b.restValue.text = Fmt.duration(prefs.defaultRest) + " entre deux séries (réglable aussi par exercice)"
        b.rest.addOnChangeListener { _, v, _ ->
            prefs.defaultRest = v.toInt()
            b.restValue.text = Fmt.duration(v.toInt()) + " entre deux séries (réglable aussi par exercice)"
        }
        b.stepValue.text = Fmt.kg(prefs.weightStep)
        b.step.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Pas des charges")
                .setSingleChoiceItems(steps.map { Fmt.kg(it) }.toTypedArray(), steps.indexOf(prefs.weightStep)) { d, i ->
                    d.dismiss(); prefs.weightStep = steps[i]; b.stepValue.text = Fmt.kg(steps[i])
                }
                .show()
        }
        b.sound.isChecked = prefs.restSound
        b.sound.setOnCheckedChangeListener { _, on -> prefs.restSound = on }
        b.vibrate.isChecked = prefs.restVibrate
        b.vibrate.setOnCheckedChangeListener { _, on -> prefs.restVibrate = on }
        b.screenOn.isChecked = prefs.keepScreenOn
        b.screenOn.setOnCheckedChangeListener { _, on -> prefs.keepScreenOn = on }

        b.unhide.setOnClickListener {
            app.scope.launch { app.store.unhideAll() }
            main.snack("Exercices réaffichés")
        }
        b.exportBackup.setOnClickListener {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
            runCatching { exportTo.launch("seances-sauvegarde-$date.json") }
        }
        b.importBackup.setOnClickListener {
            runCatching { importFrom.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
        b.version.text = "Séances ${BuildConfig.VERSION_NAME} · carnet de musculation hors-ligne"

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.store.exercises.collect { list ->
                    val n = list.count { it.hidden }
                    b.hiddenValue.text = if (n == 0) "Aucun exercice masqué" else Fmt.count(n, "exercice masqué", "exercices masqués")
                    b.unhide.isEnabled = n > 0
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
