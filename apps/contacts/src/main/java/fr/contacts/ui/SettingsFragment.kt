package fr.contacts.ui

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
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.contacts.App
import fr.contacts.BuildConfig
import fr.contacts.MainActivity
import fr.contacts.data.Accounts
import fr.contacts.data.BirthdayList
import fr.contacts.databinding.FragmentSettingsBinding
import fr.contacts.notif.BirthdayReminder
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
        val sorts = arrayOf("Prénom", "Nom de famille")
        b.sortValue.text = sorts[if (prefs.sortByFamily) 1 else 0]
        b.sort.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext()).setTitle("Trier par")
                .setSingleChoiceItems(sorts, if (prefs.sortByFamily) 1 else 0) { d, i ->
                    d.dismiss(); prefs.sortByFamily = i == 1; b.sortValue.text = sorts[i]; app.touch()
                }.show()
        }
        val displays = arrayOf("Prénom Nom", "Nom Prénom")
        b.displayValue.text = displays[if (prefs.familyFirst) 1 else 0]
        b.display.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext()).setTitle("Afficher les noms")
                .setSingleChoiceItems(displays, if (prefs.familyFirst) 1 else 0) { d, i ->
                    d.dismiss(); prefs.familyFirst = i == 1; b.displayValue.text = displays[i]; app.touch()
                }.show()
        }
        b.account.setOnClickListener { chooseAccount() }
        b.duplicates.setOnClickListener { startActivity(Intent(requireContext(), DuplicatesActivity::class.java)) }
        b.importVcf.setOnClickListener { main.pickImport() }
        b.exportVcf.setOnClickListener { main.pickExport() }

        b.birthdays.isChecked = prefs.birthdays
        b.birthdays.setOnCheckedChangeListener { _, on -> prefs.birthdays = on; reschedule(); showHour() }
        showHour()
        b.birthdayHour.setOnClickListener {
            val hours = (6..22).toList()
            MaterialAlertDialogBuilder(requireContext()).setTitle("Heure du rappel")
                .setSingleChoiceItems(hours.map { "$it h" }.toTypedArray(), hours.indexOf(prefs.birthdayHour).coerceAtLeast(0)) { d, i ->
                    d.dismiss(); prefs.birthdayHour = hours[i]; showHour(); reschedule()
                }.show()
        }
        b.upcoming.setOnClickListener { startActivity(Intent(requireContext(), BirthdaysActivity::class.java)) }
        b.defaultApp.setOnClickListener {
            runCatching { startActivity(Intent(if (Build.VERSION.SDK_INT >= 24) Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS else Settings.ACTION_SETTINGS)) }
        }
        b.notifications.setOnClickListener {
            val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + requireContext().packageName))
            runCatching { startActivity(i) }
        }
        b.version.text = "Contacts ${BuildConfig.VERSION_NAME}"
    }

    private fun showHour() {
        b.birthdayHourValue.text = "${prefs.birthdayHour} h"
        b.birthdayHour.isEnabled = prefs.birthdays
        b.birthdayHour.alpha = if (prefs.birthdays) 1f else 0.5f
    }

    private fun reschedule() {
        val ctx = requireContext().applicationContext
        app.scope.launch { runCatching { BirthdayReminder.schedule(ctx) } }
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
        viewLifecycleOwner.lifecycleScope.launch {
            val (account, next) = withContext(Dispatchers.IO) {
                runCatching { Accounts.default(ctx, prefs.defaultAccount).label() }.getOrDefault("Téléphone") to
                    runCatching { BirthdayList.upcoming(ctx).firstOrNull() }.getOrNull()
            }
            _b ?: return@launch
            b.accountValue.text = account
            b.upcomingValue.text = next?.let { "${it.name} : ${Actions.inDays(it.days).lowercase()} (${Actions.date(it.day.copy(year = null))})" }
                ?: "Aucune date d'anniversaire dans les contacts"
        }
    }

    private fun chooseAccount() {
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val accounts = withContext(Dispatchers.IO) { runCatching { Accounts.writable(ctx) }.getOrDefault(emptyList()) }
            if (accounts.size < 2) { main.snack("Seul le téléphone est disponible"); return@launch }
            val current = accounts.indexOfFirst { it.key == prefs.defaultAccount }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(requireContext()).setTitle("Compte des nouveaux contacts")
                .setSingleChoiceItems(accounts.map { it.label() }.toTypedArray(), current) { d, i ->
                    d.dismiss(); prefs.defaultAccount = accounts[i].key; b.accountValue.text = accounts[i].label()
                }.show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
