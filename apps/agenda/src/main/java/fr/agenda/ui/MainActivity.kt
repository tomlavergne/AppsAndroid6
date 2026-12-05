package fr.agenda.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.agenda.App
import fr.agenda.R
import fr.agenda.data.Cal
import fr.agenda.data.Days
import fr.agenda.data.Item
import fr.agenda.data.Kind
import fr.agenda.data.Sources
import fr.agenda.databinding.ActivityMainBinding
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** Mois, Semaine et Planning ; ajout d'un événement ; accès aux agendas et aux réglages. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val prefs get() = App.instance.prefs

    private var tab = 0
    private var month = Days.firstOfMonth(Days.today())
    private var selected = Days.today()
    private var monday = Days.monday(Days.today())
    private var planningDays = 90
    private var weekItems: List<Item> = emptyList()
    private var monthItems: List<Item> = emptyList()
    private var weekScrolled = false
    /** Numéro de chargement : un résultat arrivé après un autre plus récent est ignoré. */
    private var generation = 0

    private val dayAdapter = ItemsAdapter(::open, ::check)
    private val planAdapter = ItemsAdapter(::open, ::check)

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Build.VERSION.SDK_INT >= 33) notifPermission()
        refresh()
    }
    private val notif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startActivity(Intent(this, ImportActivity::class.java).setData(uri))
    }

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
        savedInstanceState?.let {
            month = it.getInt("month", month); selected = it.getInt("selected", selected); monday = it.getInt("monday", monday)
        }
        b.dayList.layoutManager = LinearLayoutManager(this)
        b.dayList.adapter = dayAdapter
        b.planning.layoutManager = LinearLayoutManager(this)
        b.planning.adapter = planAdapter
        b.planning.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                // Bientôt au bout : on charge les 90 jours suivants.
                updateToday()
                if (dy > 0 && lm.findLastVisibleItemPosition() >= planAdapter.itemCount - 3 && planningDays < 730) {
                    planningDays += 90
                    load()
                }
            }
        })

        b.monthView.onDay = { d ->
            if (Days.month(d) != Days.month(month)) { month = Days.firstOfMonth(d) }
            selected = d
            load()
        }
        b.monthView.onSwipe = { step(it) }
        b.weekView.onSwipe = { step(it) }
        b.weekView.onItem = ::open
        b.weekView.onSlot = { day, minute -> newEvent(day, minute) }
        b.weekHeader.onDay = ::daySheet
        b.prev.setOnClickListener { step(-1) }
        b.next.setOnClickListener { step(1) }
        b.today.setOnClickListener { goToday() }
        b.title.setOnClickListener { goToday() }
        b.menu.setOnClickListener { menu(it) }
        b.add.setOnClickListener {
            val day = when (tab) { 0 -> selected; 1 -> if (Days.today() in monday..Days.add(monday, 6)) Days.today() else monday; else -> Days.today() }
            newEvent(day, -1)
        }
        b.permAllow.setOnClickListener { askCalendar(fromButton = true) }
        b.bottomNav.setOnItemSelectedListener { item ->
            showTab(when (item.itemId) { R.id.nav_week -> 1; R.id.nav_planning -> 2; else -> 0 })
            true
        }
        tab = prefs.tab
        b.bottomNav.selectedItemId = listOf(R.id.nav_month, R.id.nav_week, R.id.nav_planning)[tab]
        if (savedInstanceState == null) handle(intent)
        if (!Cal.granted(this) && !prefs.askedCalendar) askCalendar(fromButton = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Raccourcis de l'icône : « Nouvel événement », « Aujourd'hui ». */
    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_NEW -> newEvent(Days.today(), -1)
            ACTION_TODAY -> goToday()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("month", month); outState.putInt("selected", selected); outState.putInt("monday", monday)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val ok = Cal.granted(this)
        b.permPanel.isVisible = !ok
        b.add.isVisible = ok
        if (ok) thread { runCatching { Cal.ensureDefault(this, CalColors.DEFAULT) }; runOnUiThread { load() } }
        else load()
    }

    private fun askCalendar(fromButton: Boolean) {
        val perms = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        // Refusée pour de bon : seuls les réglages d'Android peuvent encore l'accorder.
        if (fromButton && prefs.askedCalendar && perms.none { shouldShowRequestPermissionRationale(it) }) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            return
        }
        prefs.askedCalendar = true
        permission.launch(perms)
    }

    private fun notifPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ------------------------------------------------------------------ navigation

    private fun showTab(t: Int) {
        tab = t
        prefs.tab = t
        b.monthBox.isVisible = t == 0
        b.weekBox.isVisible = t == 1
        b.planning.isVisible = t == 2
        b.prev.isVisible = t != 2
        b.next.isVisible = t != 2
        if (t == 1 && selected in Days.gridStart(month)..Days.add(Days.gridStart(month), 41)) monday = Days.monday(selected)
        load()
    }

    private fun step(dir: Int) {
        when (tab) {
            0 -> {
                month = Days.addMonths(month, dir)
                selected = if (Days.month(Days.today()) == Days.month(month) && Days.year(Days.today()) == Days.year(month)) Days.today() else month
            }
            1 -> { monday = Days.add(monday, 7 * dir); selected = monday }
        }
        load()
    }

    private fun goToday() {
        val t = Days.today()
        month = Days.firstOfMonth(t); selected = t; monday = Days.monday(t)
        weekScrolled = false
        if (tab == 2) b.planning.scrollToPosition(0)
        load()
    }

    // ------------------------------------------------------------------ chargement

    private fun load() {
        val (from, to) = when (tab) {
            0 -> Days.gridStart(month) to Days.add(Days.gridStart(month), 41)
            1 -> monday to Days.add(monday, 6)
            else -> Days.today() to Days.add(Days.today(), planningDays - 1)
        }
        updateToday()
        b.title.text = when (tab) {
            0 -> Days.monthTitle(month)
            1 -> Days.weekTitle(monday)
            else -> "Planning"
        }
        val gen = ++generation
        val t = tab
        thread {
            val items = runCatching { Sources.load(this, from, to) }.getOrDefault(emptyList())
            runOnUiThread {
                if (gen != generation || isDestroyed) return@runOnUiThread
                when (t) {
                    0 -> {
                        monthItems = items
                        b.monthView.show(month, selected, items)
                        dayAdapter.submit(Row.day(items, selected))
                    }
                    1 -> {
                        weekItems = items
                        b.weekHeader.show(monday, items)
                        b.weekView.show(monday, items)
                        if (!weekScrolled) { weekScrolled = true; scrollWeek() }
                    }
                    else -> { planAdapter.submit(Row.planning(items, from, to)); b.planning.post { updateToday() } }
                }
            }
        }
    }

    /** Ouvre la semaine vers 7 h 30, ou une heure avant maintenant si c'est plus tard (semaine en cours). */
    private fun scrollWeek() {
        // Grille pas encore mesurée (onglet tout juste affiché) : on attend sa mise en page.
        if (b.weekView.height == 0 || b.weekScroll.height == 0) { b.weekView.doOnNextLayout { scrollWeek() }; return }
        val now = Days.minuteOf(System.currentTimeMillis())
        val thisWeek = Days.today() in monday..Days.add(monday, 6)
        val minute = if (thisWeek) maxOf(7 * 60 + 30, minOf(now - 60, 17 * 60)) else 7 * 60 + 30
        b.weekScroll.scrollTo(0, b.weekView.yOf(minute))
    }

    /** « Aujourd'hui » inactif quand aujourd'hui est déjà affiché. */
    private fun updateToday() {
        val t = Days.today()
        val shown = when (tab) {
            0 -> month == Days.firstOfMonth(t) && selected == t
            1 -> monday == Days.monday(t)
            else -> !b.planning.canScrollVertically(-1)
        }
        b.today.isEnabled = !shown
        b.today.alpha = if (shown) 0.38f else 1f
    }

    // ------------------------------------------------------------------ actions

    private fun open(i: Item) {
        when (i.kind) {
            Kind.EVENT -> startActivity(DetailActivity.intent(this, i.id, i.begin, i.end))
            Kind.TASK -> try {
                startActivity(Intent().setComponent(ComponentName("fr.taches", "fr.taches.ui.EditActivity")).putExtra("id", i.id))
            } catch (_: Exception) {
            }
            else -> {}
        }
    }

    private fun check(i: Item, done: Boolean) {
        thread {
            Sources.setDone(this, i.id, done)
            runOnUiThread { load() }
        }
    }

    private fun newEvent(day: Int, minute: Int) {
        if (!Cal.granted(this)) return
        startActivity(EditActivity.newIntent(this, day, minute))
    }

    /** Tous les éléments d'un jour (vue Semaine). */
    private fun daySheet(day: Int) {
        val sheet = BottomSheetDialog(this)
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this)
        val adapter = ItemsAdapter({ sheet.dismiss(); open(it) }, { i, on -> sheet.dismiss(); check(i, on) })
        rv.adapter = adapter
        adapter.submit(Row.day(weekItems, day))
        rv.setPadding(0, 0, 0, (24 * resources.displayMetrics.density).toInt())
        sheet.setContentView(rv)
        sheet.show()
    }

    private fun menu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Agendas et réglages")
        m.menu.add(0, 2, 1, "S'abonner à une adresse…")
        m.menu.add(0, 3, 2, "Importer un fichier .ics…")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> startActivity(Intent(this, CalendarsActivity::class.java))
                2 -> startActivity(Intent(this, CalendarsActivity::class.java).setAction(CalendarsActivity.ACTION_SUBSCRIBE))
                3 -> try {
                    importFile.launch(arrayOf("text/calendar", "text/x-vcalendar", "application/ics", "application/octet-stream", "text/plain"))
                } catch (_: ActivityNotFoundException) {
                }
            }
            true
        }
        m.show()
    }

    companion object {
        const val ACTION_NEW = "fr.agenda.action.NEW"
        const val ACTION_TODAY = "fr.agenda.action.TODAY"
    }
}
