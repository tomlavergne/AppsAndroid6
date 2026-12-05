package fr.habitudes.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.PopupMenu
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import fr.habitudes.App
import fr.habitudes.alarm.Scheduler
import fr.habitudes.data.Days
import fr.habitudes.data.Moment
import fr.habitudes.databinding.ActivityMainBinding
import fr.suite.core.ui.Accent

/** Les habitudes suivies, avec leurs 7 derniers jours à cocher. [ArchiveActivity] : les archivées. */
open class MainActivity : AppCompatActivity() {
    protected open val archived = false
    private lateinit var b: ActivityMainBinding
    private val db get() = App.instance.db
    private val prefs get() = App.instance.prefs
    private val adapter: HabitAdapter = HabitAdapter(
        onOpen = { startActivity(Intent(this, HabitActivity::class.java).putExtra(HabitActivity.EXTRA_ID, it.id)) },
        onDay = { h, hist, day -> Tap.day(this, h, hist, day, adapter.today) { render() } },
    )
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { warning() }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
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
        touch.attachToRecyclerView(b.list)
        if (archived) {
            b.title.text = "Archives"
            b.back.visibility = View.VISIBLE
            b.back.setOnClickListener { finish() }
            b.menu.visibility = View.GONE
            b.add.visibility = View.GONE
            b.title.setPaddingRelative(0, 0, 0, 0)
        } else {
            b.add.setOnClickListener { startActivity(Intent(this, EditActivity::class.java)) }
            b.menu.setOnClickListener { menu(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        warning()
    }

    private fun render() {
        val today = Days.today()
        adapter.today = today
        val habits = db.habits(archived)
        val hists = db.histories(today - 400)
        val grouped = habits.any { it.moment != Moment.ANY }
        val rows = mutableListOf<Row>()
        if (grouped) {
            for (m in Moment.entries) {
                val inM = habits.filter { it.moment == m }
                if (inM.isEmpty()) continue
                rows += Row.Section(m)
                inM.forEach { rows += Row.Item(it, hists[it.id].orEmpty()) }
            }
        } else habits.forEach { rows += Row.Item(it, hists[it.id].orEmpty()) }
        adapter.submit(rows)
        b.empty.visibility = if (habits.isEmpty()) View.VISIBLE else View.GONE
        b.empty.text = if (archived) "Aucune habitude archivée." else "Aucune habitude pour l'instant.\nTouche « Nouvelle habitude » pour commencer."
    }

    /** Glisser (appui long) pour changer l'ordre, à l'intérieur d'un moment. */
    private val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
            if (vh is HabitAdapter.ItemHolder) super.getMovementFlags(rv, vh) else 0

        override fun canDropOver(rv: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            adapter.canMove(current.bindingAdapterPosition, target.bindingAdapterPosition)

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (!adapter.canMove(from, to)) return false
            adapter.move(from, to)
            return true
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            db.reorder(adapter.order())
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
    })

    private fun menu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Archives")
        val review = prefs.reviewMin
        m.menu.add(0, 2, 1, if (review >= 0) "Bilan du soir : ${Days.time(review)}" else "Bilan du soir")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> startActivity(Intent(this, ArchiveActivity::class.java))
                2 -> review()
            }
            true
        }
        m.show()
    }

    /** Bilan du soir : à l'heure choisie, la liste des habitudes du jour pas encore faites. */
    private fun review() {
        val current = prefs.reviewMin
        if (current < 0) { pickReview(21 * 60); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Bilan du soir")
            .setMessage("Chaque jour à ${Days.time(current)}, une notification liste les habitudes pas encore faites (rien si tout est fait).")
            .setNegativeButton("Désactiver") { _, _ -> prefs.reviewMin = -1; Scheduler.update(this); warning() }
            .setPositiveButton("Changer l'heure") { _, _ -> pickReview(current) }
            .show()
    }

    private fun pickReview(minute: Int) {
        val p = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(minute / 60).setMinute(minute % 60)
            .setTitleText("Heure du bilan du soir")
            .build()
        p.addOnPositiveButtonClickListener {
            prefs.reviewMin = p.hour * 60 + p.minute
            prefs.lastCheck = System.currentTimeMillis()
            Scheduler.update(this)
            askNotificationsIfNeeded()
            warning()
        }
        p.show(supportFragmentManager, "review")
    }

    private fun askNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Rappels qui ne pourraient pas arriver : notifications coupées, heure exacte refusée. */
    private fun warning() {
        if (archived) return
        val pkg = Uri.parse("package:$packageName")
        var text: String? = null
        var action: Intent? = null
        val has = Scheduler.hasReminders()
        if (has && !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            text = "Les notifications sont coupées : tes rappels ne s'afficheront pas."
            action = if (Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            }
        } else if (has && Build.VERSION.SDK_INT >= 31 && !Scheduler.canExact(this)) {
            text = "Tes rappels risquent d'arriver en retard : autorise les alarmes à l'heure exacte."
            action = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
        }
        b.warning.visibility = if (text == null) View.GONE else View.VISIBLE
        b.warningText.text = text
        b.warningFix.setOnClickListener { action?.let { runCatching { startActivity(it) } } }
    }
}

/** Les habitudes archivées : même liste, sans ajout ; on les rouvre depuis leur fiche. */
class ArchiveActivity : MainActivity() {
    override val archived = true
}
