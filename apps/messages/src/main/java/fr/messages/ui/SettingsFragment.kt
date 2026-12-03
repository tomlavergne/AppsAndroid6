package fr.messages.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.messages.App
import fr.messages.BuildConfig
import fr.messages.MainActivity
import fr.messages.data.BackupIo
import fr.messages.data.Blocklist
import fr.messages.data.DefaultApp
import fr.messages.data.Phone
import fr.messages.data.Sim
import fr.messages.data.Sims
import fr.messages.databinding.FragmentSettingsBinding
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
    private val mmsSteps = listOf(0, 2, 3, 4, 6, 10)
    private var sims: List<Sim> = emptyList()

    private val exportTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        val ctx = requireContext().applicationContext
        main.snack("Export en cours…")
        app.scope.launch {
            val r = runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { BackupIo.export(ctx, it) } }
            withContext(Dispatchers.Main) {
                main.snack(r.fold({ "Sauvegarde exportée : ${it.sms} SMS et ${it.mms} MMS" }, { "Échec de l'export" }))
            }
        }
    }

    private val importFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        val ctx = requireContext().applicationContext
        if (!DefaultApp.isDefault(ctx)) { main.snack("Messages doit être l'app SMS par défaut pour importer"); return@registerForActivityResult }
        main.snack("Import en cours…")
        app.scope.launch {
            val r = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { BackupIo.import(ctx, it) } }
            withContext(Dispatchers.Main) {
                r.onSuccess { main.snack("Import terminé : ${it.sms} SMS et ${it.mms} MMS ajoutés") }
                    .onFailure {
                        if (_b != null) MaterialAlertDialogBuilder(requireContext()).setTitle("Import impossible")
                            .setMessage(it.message ?: "Fichier illisible").setPositiveButton("OK", null).show()
                    }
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

        b.sim.setOnClickListener {
            Dialogs.pickSim(requireContext(), sims, prefs.defaultSim, withDefault = true) { prefs.defaultSim = it; showSim() }
        }
        b.reports.isChecked = prefs.deliveryReports
        b.reports.setOnCheckedChangeListener { _, on -> prefs.deliveryReports = on }
        b.mmsAfterValue.text = mmsLabel(prefs.mmsAfter)
        b.mmsAfter.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Envoyer en un seul MMS")
                .setSingleChoiceItems(mmsSteps.map { mmsLabel(it) }.toTypedArray(), mmsSteps.indexOf(prefs.mmsAfter).coerceAtLeast(0)) { d, i ->
                    d.dismiss(); prefs.mmsAfter = mmsSteps[i]; b.mmsAfterValue.text = mmsLabel(mmsSteps[i])
                }
                .show()
        }
        b.simplify.isChecked = prefs.simplify
        b.simplify.setOnCheckedChangeListener { _, on -> prefs.simplify = on }
        b.counter.isChecked = prefs.counter
        b.counter.setOnCheckedChangeListener { _, on -> prefs.counter = on }

        b.notifications.setOnClickListener {
            val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + requireContext().packageName))
            runCatching { startActivity(i) }
        }
        b.blocked.setOnClickListener { blocked() }
        b.defaultApp.setOnClickListener {
            if (!DefaultApp.isDefault(requireContext())) main.requestDefault()
            else runCatching { startActivity(Intent(if (Build.VERSION.SDK_INT >= 24) Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS else Settings.ACTION_SETTINGS)) }
        }
        b.exportBackup.setOnClickListener {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
            runCatching { exportTo.launch("messages-sauvegarde-$date.json") }
        }
        b.importBackup.setOnClickListener {
            runCatching { importFrom.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
        b.version.text = "Messages ${BuildConfig.VERSION_NAME} · SMS et MMS"
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    private fun refresh() {
        val ctx = requireContext().applicationContext
        b.defaultAppValue.text = if (DefaultApp.isDefault(ctx)) "Messages est l'app SMS par défaut" else "Messages n'est pas l'app par défaut : toucher pour la choisir"
        viewLifecycleOwner.lifecycleScope.launch {
            val (s, n) = withContext(Dispatchers.IO) { Sims.list(ctx) to Blocklist.list(ctx).size }
            sims = s
            _b ?: return@launch
            showSim()
            b.blockedValue.text = when (n) { 0 -> "Aucun"; 1 -> "1 numéro"; else -> "$n numéros" }
        }
    }

    private fun showSim() {
        b.sim.visibility = if (sims.size > 1) View.VISIBLE else View.GONE
        val s = sims.firstOrNull { it.subId == prefs.defaultSim }
        b.simValue.text = if (s == null) "Selon les réglages d'Android" else "${s.short} · ${s.label}"
    }

    private fun mmsLabel(n: Int) = if (n == 0) "Jamais : découpé en plusieurs SMS" else "Au-delà de $n SMS"

    private fun blocked() {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { Blocklist.list(ctx) }
            val labels = withContext(Dispatchers.IO) { list.map { app.contacts.name(it.number).let { n -> if (n == Phone.display(it.number)) n else "$n\n${Phone.display(it.number)}" } } }
            val dlg = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Numéros bloqués")
                .setPositiveButton("Ajouter") { _, _ ->
                    Dialogs.input(requireContext(), "Bloquer un numéro", "", multiline = false, ok = "Bloquer") { n ->
                        if (n.isNotBlank()) app.scope.launch { Blocklist.block(ctx, n.trim()); withContext(Dispatchers.Main) { refresh() } }
                    }
                }
                .setNegativeButton("Fermer", null)
            if (list.isEmpty()) dlg.setMessage("Aucun numéro bloqué.")
            else dlg.setItems(labels.toTypedArray()) { _, i ->
                MaterialAlertDialogBuilder(requireContext()).setTitle("Débloquer ${labels[i].substringBefore('\n')} ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Débloquer") { _, _ -> app.scope.launch { Blocklist.unblock(ctx, list[i]); withContext(Dispatchers.Main) { refresh() } } }
                    .show()
            }
            dlg.show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
