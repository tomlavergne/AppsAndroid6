package fr.taches.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.taches.App
import fr.taches.R
import fr.taches.alarm.Scheduler
import fr.taches.data.Bucket
import fr.taches.data.Repeat
import fr.taches.data.Task
import fr.taches.data.TaskList
import fr.taches.data.Tasks
import fr.taches.databinding.ActivityMainBinding
import fr.suite.core.ui.Accent

/** Écran principal : Aujourd'hui (en retard et du jour, toutes listes) et Listes (une liste ou toutes). */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val db get() = App.instance.db
    private val prefs get() = App.instance.prefs
    private val adapter = TasksAdapter(onCheck = { check(it) }, onOpen = { open(it) })
    private var lists: List<TaskList> = emptyList()
    private val tab get() = if (b.bottomNav.selectedItemId == R.id.nav_lists) TAB_LISTS else TAB_TODAY

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        // Clavier ouvert : la barre d'onglets laisse la place à la liste. Avant Android 11 le clavier ne se
        // signale pas toujours dans les marges : on compare la hauteur de la fenêtre à celle de l'écran.
        b.root.viewTreeObserver.addOnGlobalLayoutListener {
            val r = android.graphics.Rect()
            b.root.getWindowVisibleDisplayFrame(r)
            val keyboard = b.root.rootView.height - r.bottom > b.root.rootView.height / 4
            val v = if (keyboard) View.GONE else View.VISIBLE
            if (b.bottomNav.visibility != v) b.bottomNav.visibility = v
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        touch.attachToRecyclerView(b.list)
        adapter.touchHelper = touch

        b.bottomNav.setOnItemSelectedListener { b.bottomNav.post { render() }; true }
        b.bottomNav.selectedItemId = savedInstanceState?.getInt("tab") ?: R.id.nav_today
        b.quick.setOnEditorActionListener { _, action, ev ->
            if (ev == null && action == EditorInfo.IME_ACTION_DONE) { quickAdd(); true } else false
        }
        // Touche Entrée (appui puis relâche) : une seule tâche ajoutée, le champ garde le curseur.
        b.quick.setOnKeyListener { _, code, ev ->
            if (code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER) return@setOnKeyListener false
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) quickAdd()
            true
        }
        b.quickMore.setOnClickListener {
            val (list, due) = target()
            startActivity(
                Intent(this, EditActivity::class.java).putExtra(Intent.EXTRA_TITLE, b.quick.text.toString().trim())
                    .putExtra(EditActivity.EXTRA_LIST, list).putExtra(EditActivity.EXTRA_DUE, due),
            )
            b.quick.setText("")
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        render()
        warning()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    /** Notification, raccourcis de l'icône. */
    private fun handle(i: Intent) {
        when (i.getStringExtra(EXTRA_TAB)) {
            TAB_TODAY -> b.bottomNav.selectedItemId = R.id.nav_today
            TAB_LISTS -> b.bottomNav.selectedItemId = R.id.nav_lists
        }
        when (i.action) {
            ACTION_TODAY -> b.bottomNav.selectedItemId = R.id.nav_today
            ACTION_NEW -> startActivity(Intent(this, EditActivity::class.java))
        }
    }

    // --- Affichage ---

    private fun render() {
        val now = System.currentTimeMillis()
        val today = Tasks.today(now)
        adapter.today = today
        lists = db.lists()
        val names = lists.associate { it.id to it.name }
        val selected = prefs.list.takeIf { id -> id == 0L || lists.any { it.id == id } } ?: 0L
        val inToday = tab == TAB_TODAY
        b.title.text = if (inToday) "Aujourd'hui" else "Listes"
        b.chipsScroll.visibility = if (inToday) View.GONE else View.VISIBLE
        if (!inToday) chips(selected)

        val showList = lists.size > 1 && (inToday || selected == 0L)
        val all = db.tasks(if (inToday) 0 else selected)
        val rows = mutableListOf<Row>()
        fun section(bucket: Bucket, tasks: List<Task>, header: Boolean = true) {
            if (tasks.isEmpty()) return
            if (header) rows += Row.Section(bucket.label)
            tasks.sortedWith(Tasks.order).forEach {
                rows += Row.Item(it, bucket, if (showList) names[it.listId] else null, draggable = !inToday && selected != 0L)
            }
        }
        val open = all.filter { !it.done }
        val byBucket = open.groupBy { Tasks.bucket(it, today) }
        section(Bucket.OVERDUE, byBucket[Bucket.OVERDUE].orEmpty())
        // Onglet Aujourd'hui sans retard : le titre de l'écran suffit.
        section(Bucket.TODAY, byBucket[Bucket.TODAY].orEmpty(), header = !inToday || byBucket[Bucket.OVERDUE].orEmpty().isNotEmpty())
        if (!inToday) {
            section(Bucket.UPCOMING, byBucket[Bucket.UPCOMING].orEmpty())
            section(Bucket.NONE, byBucket[Bucket.NONE].orEmpty())
        }
        // Terminées : celles du jour dans l'onglet Aujourd'hui, toutes dans Listes.
        val startOfDay = Tasks.at(today, 0)
        val done = all.filter { it.done && (!inToday || it.doneAt >= startOfDay) }.sortedByDescending { it.doneAt }
        if (done.isNotEmpty()) {
            val expanded = prefs.showDone
            rows += Row.Section(
                label = "Terminées (${done.size}) " + if (expanded) "▾" else "▸",
                action = if (!inToday && expanded) "Vider" else null,
                onAction = { clearDone(selected) },
                onClick = { prefs.showDone = !expanded; render() },
            )
            if (expanded) done.forEach { rows += Row.Item(it, Bucket.DONE, if (showList) names[it.listId] else null, false) }
        }
        adapter.rows = rows
        b.empty.text = when {
            inToday && done.isNotEmpty() -> "Tout est fait pour aujourd'hui."
            inToday -> "Rien de prévu aujourd'hui."
            else -> "Aucune tâche.\nÉcris-en une en bas de l'écran."
        }
        b.empty.visibility = if (open.isEmpty() && (inToday || done.isEmpty())) View.VISIBLE else View.GONE
    }

    private fun chips(selected: Long) {
        b.chips.setOnCheckedStateChangeListener(null)
        b.chips.removeAllViews()
        fun chip(text: String, id: Long): Chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            this.text = text
            isCheckable = true
            isChecked = id == selected
            tag = id
            setOnClickListener { if (prefs.list != id) { prefs.list = id; render() } else isChecked = true }
        }
        b.chips.addView(chip("Toutes", 0))
        lists.forEach { l ->
            b.chips.addView(chip(l.name, l.id).apply { setOnLongClickListener { editList(l); true } })
        }
        b.chips.addView(Chip(this).apply {
            text = "+"
            contentDescription = "Nouvelle liste"
            isCheckable = false
            setOnClickListener { newList() }
        })
    }

    // --- Tâches ---

    /** Liste et échéance des tâches ajoutées depuis l'onglet affiché. */
    private fun target(): Pair<Long, Int> {
        val first = lists.firstOrNull()?.id ?: db.lists().first().id
        return if (tab == TAB_TODAY) first to Tasks.today(System.currentTimeMillis())
        else (prefs.list.takeIf { id -> lists.any { it.id == id } } ?: first) to 0
    }

    private fun quickAdd() {
        val title = b.quick.text.toString().trim()
        if (title.isEmpty()) return
        val (list, due) = target()
        val now = System.currentTimeMillis()
        db.save(Task(listId = list, title = title, dueDay = due, anchor = if (due != 0) Tasks.dom(due) else 0, created = now))
        b.quick.setText("")
        render()
        b.list.post { b.list.smoothScrollToPosition((adapter.itemCount - 1).coerceAtLeast(0)) }
    }

    private fun open(t: Task) = startActivity(Intent(this, EditActivity::class.java).putExtra(EditActivity.EXTRA_ID, t.id))

    private fun check(t: Task) {
        val now = System.currentTimeMillis()
        val today = Tasks.today(now)
        val updated = if (t.done) t.copy(doneAt = 0) else Tasks.complete(t, now, today)
        db.save(updated)
        Scheduler.changed(this, t.id)
        render()
        if (t.done) return
        val text = if (t.repeat != Repeat.NONE) "Prochaine fois : " + Tasks.dueLabel(updated.dueDay, today).lowercaseFirst() else "Tâche terminée"
        Snackbar.make(b.list, text, UNDO_MS).setAction("Annuler") {
            db.save(t)
            Scheduler.changed(this)
            render()
        }.show()
    }

    private fun String.lowercaseFirst() = if (this == "Aujourd'hui" || this == "Demain") lowercase() else this

    private fun clearDone(listId: Long) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Vider les tâches terminées ?")
            .setMessage(if (listId == 0L) "Les tâches terminées de toutes les listes seront supprimées." else "Les tâches terminées de cette liste seront supprimées.")
            .setPositiveButton("Vider") { _, _ -> db.clearDone(listId); render() }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Glisser pour réordonner, balayer pour supprimer (avec « Annuler »). */
    private val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
        private var moved = false

        override fun isLongPressDragEnabled() = false

        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val r = adapter.rows.getOrNull(vh.bindingAdapterPosition) as? Row.Item ?: return 0
            val drag = if (r.draggable) ItemTouchHelper.UP or ItemTouchHelper.DOWN else 0
            return makeMovementFlags(drag, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
        }

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (!adapter.canSwap(from, to)) return false
            adapter.swap(from, to)
            moved = true
            return true
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            if (!moved) return
            moved = false
            val r = adapter.rows.getOrNull(vh.bindingAdapterPosition) as? Row.Item ?: return
            // Les tâches du même groupe reprennent leurs positions, dans le nouvel ordre.
            val group = adapter.rows.filterIsInstance<Row.Item>().filter { it.bucket == r.bucket && it.task.dueDay == r.task.dueDay && it.draggable }
            db.reorder(group.map { it.task.id }, group.map { it.task.position }.sorted())
            render()
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
            val r = adapter.rows.getOrNull(vh.bindingAdapterPosition) as? Row.Item ?: return render()
            db.delete(r.task.id)
            Scheduler.changed(this@MainActivity, r.task.id)
            render()
            Snackbar.make(b.list, "Tâche supprimée", UNDO_MS).setAction("Annuler") {
                db.restore(r.task)
                Scheduler.changed(this@MainActivity)
                render()
            }.show()
        }
    })

    // --- Listes ---

    private fun nameDialog(title: String, initial: String, ok: String, done: (String) -> Unit) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val field = EditText(this).apply {
            setText(initial)
            setSelection(initial.length)
            hint = "Nom de la liste"
            isSingleLine = true
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val box = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(field) }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(ok) { _, _ -> field.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton("Annuler", null)
            .show()
        field.requestFocus()
    }

    private fun newList() = nameDialog("Nouvelle liste", "", "Créer") { name ->
        prefs.list = db.addList(name.take(40))
        render()
    }

    private fun editList(l: TaskList) {
        MaterialAlertDialogBuilder(this)
            .setTitle(l.name)
            .setItems(arrayOf("Renommer", "Supprimer")) { _, which ->
                if (which == 0) nameDialog("Renommer la liste", l.name, "Renommer") { db.renameList(l.id, it.take(40)); render() }
                else deleteList(l)
            }
            .show()
    }

    private fun deleteList(l: TaskList) {
        if (lists.size <= 1) {
            Snackbar.make(b.list, "Il faut garder au moins une liste.", Snackbar.LENGTH_SHORT).show()
            return
        }
        val count = db.tasks(l.id).count { !it.done }
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer « ${l.name} » ?")
            .setMessage(
                when (count) {
                    0 -> "La liste et ses tâches terminées seront supprimées."
                    1 -> "Sa tâche à faire sera aussi supprimée."
                    else -> "Ses $count tâches à faire seront aussi supprimées."
                },
            )
            .setPositiveButton("Supprimer") { _, _ ->
                db.deleteList(l.id)
                if (prefs.list == l.id) prefs.list = 0
                Scheduler.changed(this)
                render()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // --- Rappels empêchés ---

    private fun warning() {
        val hasReminders = db.open().any { Tasks.reminder(it) > 0 }
        val pkg = Uri.parse("package:$packageName")
        var text: String? = null
        var action: Intent? = null
        if (hasReminders && !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            text = "Les notifications sont coupées : tes rappels ne s'afficheront pas."
            action = if (Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            }
        } else if (hasReminders && Build.VERSION.SDK_INT >= 31 && !Scheduler.canExact(this)) {
            text = "Tes rappels risquent d'arriver en retard : autorise les alarmes à l'heure exacte."
            action = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
        }
        b.warning.visibility = if (text == null) View.GONE else View.VISIBLE
        b.warningText.text = text
        b.warningFix.setOnClickListener { action?.let { runCatching { startActivity(it) } } }
    }

    companion object {
        /** Temps laissé pour « Annuler ». */
        private const val UNDO_MS = 6000
        const val EXTRA_TAB = "tab"
        const val TAB_TODAY = "today"
        const val TAB_LISTS = "lists"
        const val ACTION_NEW = "fr.taches.action.NEW"
        const val ACTION_TODAY = "fr.taches.action.TODAY"
    }
}
