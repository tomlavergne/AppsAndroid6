package fr.horloge.ui

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import fr.horloge.App
import fr.horloge.alarm.Notifs
import fr.horloge.alarm.Scheduler
import fr.horloge.data.Alarm
import fr.horloge.data.Alarms
import fr.horloge.databinding.FragmentAlarmsBinding
import fr.horloge.databinding.ItemAlarmBinding
import fr.suite.core.ui.R as UiR
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Onglet Réveils : le prochain réveil, la liste avec interrupteurs, + pour ajouter. */
class AlarmsFragment : TickFragment() {
    private var _b: FragmentAlarmsBinding? = null
    private val b get() = _b!!
    private val store get() = App.instance.store
    private val adapter = AlarmAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentAlarmsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.add.setOnClickListener { startActivity(EditAlarmActivity.intent(requireContext(), null)) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    override fun interval() = 15_000L

    override fun tick() {
        val b = _b ?: return
        val now = System.currentTimeMillis()
        val list = Alarms.sorted(store.alarms)
        val next = Alarms.soonest(list, now)
        if (next == null) {
            b.nextLabel.visibility = View.GONE
            b.nextTitle.text = "Aucun réveil actif"
            b.nextIn.visibility = View.GONE
        } else {
            b.nextLabel.visibility = View.VISIBLE
            b.nextTitle.text = Alarms.whenLabel(next.second, now).replaceFirstChar { it.uppercase() }
            b.nextIn.text = "Sonne " + Alarms.inLabel(next.second - now)
            b.nextIn.visibility = View.VISIBLE
        }
        adapter.items = list
        adapter.notifyDataSetChanged()
        b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        b.nextTitle.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        warning()
    }

    /** Ce qui empêcherait un réveil de sonner correctement, avec le réglage qui le corrige. */
    private fun warning() {
        val ctx = requireContext()
        val pkg = Uri.parse("package:${ctx.packageName}")
        val fullScreen = Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        var text: String? = null
        var action: Intent? = null
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
            text = "Les notifications sont coupées : le minuteur et les rappels ne s'afficheront pas."
            action = if (Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            }
        } else if (Build.VERSION.SDK_INT >= 31 && !Scheduler.canExact(ctx)) {
            text = "Les réveils risquent de sonner en retard : autorisez les alarmes à l'heure exacte."
            action = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
        } else if (!fullScreen && Build.VERSION.SDK_INT >= 34) {
            text = "L'écran de sonnerie ne s'affichera pas sur le téléphone verrouillé."
            action = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
        }
        b.warning.visibility = if (text == null) View.GONE else View.VISIBLE
        b.warningText.text = text
        b.warningFix.setOnClickListener { action?.let { runCatching { startActivity(it) } } }
    }

    private fun toggle(a: Alarm, on: Boolean) {
        val ctx = requireContext()
        store.save(a.copy(enabled = on, snoozedUntil = 0))
        Notifs.cancelSnooze(ctx, a.id)
        Scheduler.reschedule(ctx)
        if (on) {
            val now = System.currentTimeMillis()
            Toast.makeText(ctx, "Sonne " + Alarms.inLabel(Alarms.next(a, now) - now), Toast.LENGTH_SHORT).show()
        }
        tick()
    }

    private inner class AlarmAdapter : RecyclerView.Adapter<AlarmAdapter.H>() {
        var items = emptyList<Alarm>()

        inner class H(val v: ItemAlarmBinding) : RecyclerView.ViewHolder(v.root)

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = H(ItemAlarmBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, pos: Int) {
            val a = items[pos]
            val ctx = h.v.root.context
            val now = System.currentTimeMillis()
            h.v.time.text = Alarms.time(a.hour, a.minute)
            h.v.time.setTextColor(ContextCompat.getColor(ctx, if (a.enabled) UiR.color.on_bg else UiR.color.muted))
            h.v.info.text = listOf(a.label, Alarms.daysLabel(a.days)).filter { it.isNotBlank() }.joinToString(" · ")
            val snoozed = a.snoozedUntil > now
            h.v.snooze.visibility = if (snoozed) View.VISIBLE else View.GONE
            if (snoozed) h.v.snooze.text = "Rappel à " + SimpleDateFormat("H:mm", Locale.FRANCE).format(Date(a.snoozedUntil))
            h.v.snooze.setTextColor(MaterialColors.getColor(h.v.snooze, androidx.appcompat.R.attr.colorPrimary))
            h.v.toggle.setOnCheckedChangeListener(null)
            h.v.toggle.isChecked = a.enabled
            h.v.toggle.setOnCheckedChangeListener { _, on -> toggle(a, on) }
            h.v.root.setOnClickListener { startActivity(EditAlarmActivity.intent(ctx, a.id)) }
        }
    }
}
