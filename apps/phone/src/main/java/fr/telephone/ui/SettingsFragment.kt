package fr.telephone.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.telephone.App
import fr.telephone.BuildConfig
import fr.telephone.MainActivity
import fr.telephone.call.Dialer
import fr.telephone.data.Blocklist
import fr.telephone.data.DefaultApp
import fr.telephone.data.Phone
import fr.telephone.databinding.FragmentSettingsBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val prefs get() = app.prefs
    private val main get() = requireActivity() as MainActivity
    private val themes = arrayOf("Sombre", "Clair", "Selon le système")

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

        b.blockHidden.isChecked = prefs.blockHidden
        b.blockHidden.setOnCheckedChangeListener { _, on -> prefs.blockHidden = on }
        b.blockUnknown.isChecked = prefs.blockUnknown
        b.blockUnknown.setOnCheckedChangeListener { _, on -> prefs.blockUnknown = on }
        b.blockTelemarketing.isChecked = prefs.blockTelemarketing
        b.blockTelemarketing.setOnCheckedChangeListener { _, on -> prefs.blockTelemarketing = on }
        b.filterNote.text = "Les appels rejetés restent visibles dans Récents. Tes contacts passent toujours." +
            if (Build.VERSION.SDK_INT < 24) " Sous Android 6, l'appel est rejeté dès son arrivée : la sonnerie peut s'entendre une fraction de seconde." else ""
        b.blocked.setOnClickListener { blocked() }

        b.voicemail.setOnClickListener { if (!Dialer.voicemail(requireContext())) main.snack("Impossible d'appeler la messagerie") }
        b.dialTones.isChecked = prefs.dialTones
        b.dialTones.setOnCheckedChangeListener { _, on -> prefs.dialTones = on }
        b.callSettings.setOnClickListener {
            runCatching { startActivity(Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)) }.onFailure { main.snack("Réglages indisponibles") }
        }
        b.notifications.setOnClickListener {
            val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + requireContext().packageName))
            runCatching { startActivity(i) }
        }
        b.defaultApp.setOnClickListener {
            if (!DefaultApp.isDefault(requireContext())) main.requestDefault()
            else runCatching { startActivity(Intent(if (Build.VERSION.SDK_INT >= 24) Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS else Settings.ACTION_SETTINGS)) }
        }
        b.version.text = "Téléphone ${BuildConfig.VERSION_NAME} · appels"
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
        b.defaultAppValue.text = if (DefaultApp.isDefault(ctx)) "Téléphone est l'app d'appel par défaut" else "Téléphone n'est pas l'app par défaut : toucher pour la choisir"
        viewLifecycleOwner.lifecycleScope.launch {
            val (n, vm) = withContext(Dispatchers.IO) { Blocklist.list(ctx).size to Dialer.voicemailNumber(ctx) }
            _b ?: return@launch
            b.blockedValue.text = when (n) { 0 -> "Aucun"; 1 -> "1 numéro"; else -> "$n numéros" }
            b.voicemailValue.text = (if (vm != null) Phone.display(vm) + " · " else "") + "toucher pour appeler (ou appui long sur 1)"
        }
    }

    private fun blocked() {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { Blocklist.list(ctx) }
            val labels = withContext(Dispatchers.IO) { list.map { app.contacts.name(it.number).let { n -> if (n == Phone.display(it.number)) n else "$n\n${Phone.display(it.number)}" } } }
            val dlg = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Numéros bloqués")
                .setPositiveButton("Ajouter") { _, _ ->
                    Dialogs.input(requireContext(), "Bloquer un numéro", "", multiline = false, ok = "Bloquer") { n ->
                        if (n.isNotBlank()) app.scope.launch { Blocklist.block(ctx, n.trim()); withContext(Dispatchers.Main) { if (_b != null) refresh() } }
                    }
                }
                .setNegativeButton("Fermer", null)
            if (list.isEmpty()) dlg.setMessage("Aucun numéro bloqué.")
            else dlg.setItems(labels.toTypedArray()) { _, i ->
                MaterialAlertDialogBuilder(requireContext()).setTitle("Débloquer ${labels[i].substringBefore('\n')} ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Débloquer") { _, _ -> app.scope.launch { Blocklist.unblock(ctx, list[i]); withContext(Dispatchers.Main) { if (_b != null) refresh() } } }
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
