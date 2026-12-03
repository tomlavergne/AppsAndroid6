package fr.seances.workout

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.seances.App
import fr.seances.data.DoneSet
import fr.seances.data.ExType
import fr.seances.data.Exercise
import fr.seances.data.WSet
import fr.seances.data.Workout
import fr.seances.databinding.ActivityWorkoutBinding
import fr.seances.databinding.ItemAddExerciseBinding
import fr.seances.databinding.ItemExFooterBinding
import fr.seances.databinding.ItemExHeaderBinding
import fr.seances.databinding.ItemSetBinding
import fr.seances.stats.Fmt
import fr.seances.stats.Stats
import fr.seances.ui.Dialogs
import fr.seances.ui.ExerciseActivity
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import fr.suite.core.ui.R as CoreR

/**
 * Séance en cours (ou terminée, pour la corriger). Chaque modification est enregistrée tout de
 * suite : on peut quitter l'écran, l'app, ou redémarrer le téléphone sans rien perdre.
 */
class WorkoutActivity : AppCompatActivity() {
    private lateinit var b: ActivityWorkoutBinding
    private val app get() = App.instance
    private val store get() = app.store
    private val prefs get() = app.prefs

    private var workout: Workout? = null
    private var sets: MutableList<WSet> = mutableListOf()
    /** Dernière séance de chaque exercice (« la dernière fois »). */
    private val lastTime = HashMap<Long, List<DoneSet>>()
    private val adapter = Adapter()
    private val handler = Handler(Looper.getMainLooper())
    private var askedNotif = false

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityWorkoutBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.itemAnimator = null
        b.back.setOnClickListener { finish() }
        b.finish.setOnClickListener { confirmFinish() }
        b.menu.setOnClickListener { workoutMenu(it) }
        b.restMinus.setOnClickListener { RestTimer.add(this, -15); tick.run() }
        b.restPlus.setOnClickListener { RestTimer.add(this, 15); tick.run() }
        b.restSkip.setOnClickListener { RestTimer.stop(this); tick.run() }
        load(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_ID)) load(intent)
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    /** Séance demandée, sinon celle en cours (ouverture depuis la notification du minuteur). */
    private fun load(i: Intent) {
        val wanted = i.getLongExtra(EXTRA_ID, -1)
        lifecycleScope.launch {
            val w = withContext(Dispatchers.IO) { if (wanted > 0) store.workout(wanted) else store.runningWorkout() }
            if (w == null) { finish(); return@launch }
            workout = w
            b.title.text = w.name
            b.finish.text = if (w.running) "Terminer" else "OK"
            reload()
        }
    }

    private fun reload() {
        val w = workout ?: return
        lifecycleScope.launch {
            val (list, last) = withContext(Dispatchers.IO) {
                val l = store.sets(w.id)
                l to l.map { it.exercise }.distinct().associateWith { store.lastSets(it, w.id) }
            }
            sets = list.toMutableList()
            lastTime.putAll(last)
            adapter.rebuild()
        }
    }

    // ---------------------------------------------------------------- chronomètre et repos

    private val tick = object : Runnable {
        override fun run() {
            val w = workout
            if (w != null) {
                b.clock.text = if (w.running) "⏱ " + Fmt.clock((System.currentTimeMillis() - w.started) / 1000)
                else "Séance terminée — modification"
            }
            val left = RestTimer.remaining()
            b.restBar.visibility = if (left > 0) View.VISIBLE else View.GONE
            if (left > 0) {
                b.restText.text = "⏱ " + Fmt.clock(left.toLong())
                val total = prefs.restTotal.coerceAtLeast(1)
                b.restProgress.progress = (1000 * left / total).coerceIn(0, 1000)
            }
            handler.removeCallbacks(this)
            handler.postDelayed(this, 500)
        }
    }

    private fun startRest(e: Exercise) {
        if (e.type == ExType.STRETCH) return
        val sec = if (e.rest > 0) e.rest else prefs.defaultRest
        if (Build.VERSION.SDK_INT >= 33 && !askedNotif &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotif = true
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        RestTimer.start(this, sec)
        tick.run()
    }

    // ---------------------------------------------------------------- modifications

    private fun save(s: WSet) {
        val i = sets.indexOfFirst { it.id == s.id }
        if (i >= 0) sets[i] = s
        app.scope.launch { store.updateSet(s) }
        adapter.refreshSet(s.id)
    }

    /**
     * Modifie une série ; les séries suivantes du même exercice, pas encore validées et qui
     * avaient la même valeur, suivent (on règle la charge une fois pour toutes les séries).
     */
    private fun change(s: WSet, f: (WSet) -> WSet) {
        val now = f(s)
        save(now)
        sets.filter { it.order == s.order && it.index > s.index && !it.done && !it.warmup }.forEach { o ->
            var n = o
            if (o.weight == s.weight && now.weight != s.weight) n = n.copy(weight = now.weight)
            if (o.reps == s.reps && now.reps != s.reps) n = n.copy(reps = now.reps)
            if (o.seconds == s.seconds && now.seconds != s.seconds) n = n.copy(seconds = now.seconds)
            if (n != o) save(n)
        }
    }

    private fun toggleDone(s: WSet) {
        val e = store.exercise(s.exercise) ?: return
        val now = s.copy(done = !s.done)
        save(now)
        if (!now.done) return
        startRest(e)
        if (now.warmup) return
        // Records : par rapport aux séances précédentes et aux séries déjà validées de celle-ci
        val w = workout ?: return
        val current = sets.filter { it.exercise == s.exercise && it.done && !it.warmup && it.id != s.id }
            .map { DoneSet(w.id, w.started, it.weight, it.reps, it.seconds) }
        lifecycleScope.launch {
            val history = withContext(Dispatchers.IO) { store.history(s.exercise, w.id) }
            val records = Stats.newRecords(e.type, DoneSet(w.id, w.started, now.weight, now.reps, now.seconds), history + current)
            if (records.isNotEmpty()) {
                Snackbar.make(b.root, "Nouveau record ! " + records.joinToString(" · "), Snackbar.LENGTH_LONG)
                    .setAnchorView(if (b.restBar.visibility == View.VISIBLE) b.restBar else null)
                    .show()
                RestTimer.vibrate(this@WorkoutActivity, longArrayOf(0, 60, 80, 60))
            }
        }
    }

    private fun setMenu(s: WSet) {
        MaterialAlertDialogBuilder(this)
            .setItems(arrayOf(if (s.warmup) "Série normale" else "Série d'échauffement", "Supprimer la série")) { _, i ->
                if (i == 0) save(s.copy(warmup = !s.warmup))
                else {
                    sets.removeAll { it.id == s.id }
                    app.scope.launch { store.deleteSet(s.id) }
                    adapter.rebuild()
                }
            }
            .show()
    }

    private fun exerciseMenu(anchor: View, order: Int, e: Exercise) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Monter")
        pm.menu.add(0, 2, 1, "Descendre")
        pm.menu.add(0, 3, 2, "Repos : " + Fmt.duration(if (e.rest > 0) e.rest else prefs.defaultRest))
        pm.menu.add(0, 4, 3, "Voir la fiche")
        pm.menu.add(0, 5, 4, "Retirer de la séance")
        pm.setOnMenuItemClickListener { item ->
            val w = workout ?: return@setOnMenuItemClickListener true
            when (item.itemId) {
                1, 2 -> lifecycleScope.launch {
                    withContext(Dispatchers.IO) { store.moveExerciseInWorkout(w.id, order, if (item.itemId == 1) -1 else 1) }
                    reload()
                }
                3 -> Dialogs.number(this, "Repos après chaque série (secondes)", (if (e.rest > 0) e.rest else prefs.defaultRest).toString(), false) { v ->
                    app.scope.launch { store.saveExercise(e.copy(rest = v.toInt().coerceIn(0, 900))) }
                }
                4 -> startActivity(Intent(this, ExerciseActivity::class.java).putExtra(ExerciseActivity.EXTRA_ID, e.id))
                5 -> MaterialAlertDialogBuilder(this)
                    .setTitle("Retirer « ${e.name} » de la séance ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Retirer") { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { store.removeExerciseFromWorkout(w.id, order) }
                            reload()
                        }
                    }
                    .show()
            }
            true
        }
        pm.show()
    }

    private fun workoutMenu(anchor: View) {
        val w = workout ?: return
        val pm = PopupMenu(this, anchor)
        if (sets.any { !it.done && store.exercise(it.exercise)?.type == ExType.STRETCH }) pm.menu.add(0, 1, 0, "Étirements guidés")
        pm.menu.add(0, 2, 1, "Renommer la séance")
        pm.menu.add(0, 3, 2, if (w.running) "Abandonner la séance" else "Supprimer la séance")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> guide(sets.filter { !it.done && store.exercise(it.exercise)?.type == ExType.STRETCH })
                2 -> rename(w)
                3 -> MaterialAlertDialogBuilder(this)
                    .setTitle(if (w.running) "Abandonner la séance ?" else "Supprimer la séance ?")
                    .setMessage("Toutes ses séries seront effacées.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton(if (w.running) "Abandonner" else "Supprimer") { _, _ ->
                        RestTimer.stop(this)
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { store.deleteWorkout(w.id) }
                            finish()
                        }
                    }
                    .show()
            }
            true
        }
        pm.show()
    }

    private fun rename(w: Workout) {
        val input = EditText(this).apply { setText(w.name); selectAll() }
        val box = FrameLayout(this).apply { val p = (20 * resources.displayMetrics.density).toInt(); setPadding(p, p / 2, p, 0); addView(input) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Nom de la séance")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { w.name }
                workout = w.copy(name = name)
                b.title.text = name
                app.scope.launch { store.renameWorkout(w.id, name) }
            }
            .show()
    }

    /** Minuteur guidé sur des séries chronométrées (étirements, gainage…), validées au fur et à mesure. */
    private fun guide(list: List<WSet>) {
        val steps = list.flatMapIndexed { i, s ->
            val e = store.exercise(s.exercise) ?: return@flatMapIndexed emptyList()
            Countdown.stepsFor(e.name, s.seconds, e.perSide, first = i == 0) {
                val cur = sets.firstOrNull { it.id == s.id } ?: return@stepsFor
                if (!cur.done) save(cur.copy(done = true))
            }
        }
        Countdown(this, steps).show()
    }

    // ---------------------------------------------------------------- fin de séance

    private fun confirmFinish() {
        val w = workout ?: return
        val done = sets.filter { it.done && !it.warmup }
        if (!w.running) {
            app.scope.launch { store.finishWorkout(w.id, w.note) }
            finish()
            return
        }
        if (done.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Aucune série validée")
                .setMessage("Valide tes séries avec ✓ au fur et à mesure. Terminer maintenant supprime cette séance.")
                .setNegativeButton("Continuer", null)
                .setPositiveButton("Supprimer la séance") { _, _ ->
                    RestTimer.stop(this)
                    lifecycleScope.launch { withContext(Dispatchers.IO) { store.deleteWorkout(w.id) }; finish() }
                }
                .show()
            return
        }
        val volume = done.filter { store.exercise(it.exercise)?.type == ExType.WEIGHT }.sumOf { it.weight * it.reps }
        val minutes = (System.currentTimeMillis() - w.started) / 1000
        val summary = buildString {
            append("Durée : ${Fmt.clock(minutes)}\n")
            append(Fmt.count(done.map { it.exercise }.distinct().size, "exercice", "exercices") + " · " + Fmt.count(done.size, "série", "séries"))
            if (volume > 0) append("\nVolume : ${Fmt.kg(volume)}")
            val skipped = sets.count { !it.done }
            if (skipped > 0) append("\n\n" + Fmt.count(skipped, "série non validée sera retirée", "séries non validées seront retirées") + ".")
        }
        val note = EditText(this).apply { hint = "Note (facultatif)"; setText(w.note) }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val p = (24 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 3, p, 0)
            addView(android.widget.TextView(this@WorkoutActivity).apply { text = summary; setTextAppearance(fr.seances.R.style.L_Primary) })
            addView(note)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Terminer la séance ?")
            .setView(box)
            .setNegativeButton("Continuer", null)
            .setPositiveButton("Terminer") { _, _ ->
                RestTimer.stop(this)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { store.finishWorkout(w.id, note.text.toString().trim()) }
                    finish()
                }
            }
            .show()
    }

    // ---------------------------------------------------------------- liste

    private sealed class Item {
        class Header(val order: Int, val exercise: Exercise) : Item()
        class SetRow(val set: WSet, val exercise: Exercise, val number: Int) : Item()
        class Footer(val order: Int, val exercise: Exercise) : Item()
        object Add : Item()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<Item> = emptyList()

        fun rebuild() {
            val out = ArrayList<Item>()
            sets.groupBy { it.order }.toSortedMap().forEach { (order, list) ->
                val e = store.exercise(list.first().exercise) ?: Exercise(list.first().exercise, "Exercice supprimé", "", ExType.WEIGHT)
                out += Item.Header(order, e)
                var n = 0
                list.sortedBy { it.index }.forEach { s -> out += Item.SetRow(s, e, if (s.warmup) 0 else ++n) }
                out += Item.Footer(order, e)
            }
            out += Item.Add
            items = out
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        fun refreshSet(id: Long) {
            val i = items.indexOfFirst { it is Item.SetRow && it.set.id == id }
            if (i < 0) return
            val old = items[i] as Item.SetRow
            val s = sets.firstOrNull { it.id == id } ?: return
            if (s.warmup != old.set.warmup) { rebuild(); return }
            items = items.toMutableList().also { it[i] = Item.SetRow(s, old.exercise, old.number) }
            notifyItemChanged(i)
        }

        override fun getItemCount() = items.size

        override fun getItemViewType(position: Int) = when (items[position]) {
            is Item.Header -> 0
            is Item.SetRow -> 1
            is Item.Footer -> 2
            Item.Add -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> Holder(ItemExHeaderBinding.inflate(inf, parent, false))
                1 -> Holder(ItemSetBinding.inflate(inf, parent, false))
                2 -> Holder(ItemExFooterBinding.inflate(inf, parent, false))
                else -> Holder(ItemAddExerciseBinding.inflate(inf, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val h = holder as Holder<*>
            when (val item = items[position]) {
                is Item.Header -> bindHeader(h.v as ItemExHeaderBinding, item)
                is Item.SetRow -> bindSet(h.v as ItemSetBinding, item)
                is Item.Footer -> bindFooter(h.v as ItemExFooterBinding, item)
                Item.Add -> (h.v as ItemAddExerciseBinding).add.setOnClickListener { addExercise() }
            }
        }
    }

    private class Holder<T : androidx.viewbinding.ViewBinding>(val v: T) : RecyclerView.ViewHolder(v.root)

    private fun bindHeader(v: ItemExHeaderBinding, item: Item.Header) {
        val e = item.exercise
        v.name.text = e.name
        val last = lastTime[e.id].orEmpty()
        v.info.text = listOfNotNull(
            when (e.type) { ExType.WEIGHT -> "kg × rép."; ExType.BODYWEIGHT -> "lest × rép."; else -> null },
            e.muscle.takeIf { it.isNotEmpty() },
            if (last.isEmpty()) "première fois" else "dernière fois : " + last.joinToString(", ") { describe(e.type, it.weight, it.reps, it.seconds) },
        ).joinToString(" · ")
        v.more.setOnClickListener { exerciseMenu(it, item.order, e) }
        v.name.setOnClickListener { startActivity(Intent(this, ExerciseActivity::class.java).putExtra(ExerciseActivity.EXTRA_ID, e.id)) }
    }

    private fun bindSet(v: ItemSetBinding, item: Item.SetRow) {
        val s = item.set
        val e = item.exercise
        val step = prefs.weightStep
        v.index.text = if (s.warmup) "É" else item.number.toString()
        v.index.setOnClickListener { setMenu(s) }
        v.row.setOnLongClickListener { setMenu(s); true }

        val timed = e.type.timed
        v.weightBox.visibility = if (timed) View.GONE else View.VISIBLE
        v.play.visibility = if (timed) View.VISIBLE else View.GONE
        if (!timed) {
            // Sans l'unité (rappelée dans l'en-tête) : la case est étroite sur un petit écran
            v.weight.text = if (e.type == ExType.BODYWEIGHT) (if (s.weight == 0.0) "PdC" else (if (s.weight > 0) "+" else "−") + Fmt.num(kotlin.math.abs(s.weight))) else Fmt.num(s.weight)
            v.weightMinus.setOnClickListener { change(s) { it.copy(weight = if (e.type == ExType.WEIGHT) (it.weight - step).coerceAtLeast(0.0) else it.weight - step) } }
            v.weightPlus.setOnClickListener { change(s) { it.copy(weight = it.weight + step) } }
            v.weight.setOnClickListener {
                Dialogs.number(this, if (e.type == ExType.WEIGHT) "Charge (kg)" else "Lest (+ kg) ou assistance (− kg)", Fmt.num(s.weight), true) {
                    v2 -> change(s) { it.copy(weight = if (e.type == ExType.WEIGHT) v2.coerceAtLeast(0.0) else v2) }
                }
            }
            v.reps.text = "× ${s.reps}"
            v.repsMinus.setOnClickListener { change(s) { it.copy(reps = (it.reps - 1).coerceAtLeast(0)) } }
            v.repsPlus.setOnClickListener { change(s) { it.copy(reps = it.reps + 1) } }
            v.reps.setOnClickListener { Dialogs.number(this, "Répétitions", s.reps.toString(), false) { v2 -> change(s) { it.copy(reps = v2.toInt().coerceAtLeast(0)) } } }
        } else {
            v.reps.text = Fmt.duration(s.seconds)
            v.repsMinus.setOnClickListener { change(s) { it.copy(seconds = (it.seconds - 5).coerceAtLeast(5)) } }
            v.repsPlus.setOnClickListener { change(s) { it.copy(seconds = it.seconds + 5) } }
            v.reps.setOnClickListener { Dialogs.number(this, "Durée (secondes)", s.seconds.toString(), false) { v2 -> change(s) { it.copy(seconds = v2.toInt().coerceAtLeast(1)) } } }
            v.play.setOnClickListener {
                val steps = Countdown.stepsFor(e.name, s.seconds, e.type == ExType.STRETCH && e.perSide, first = true) {
                    val cur = sets.firstOrNull { it.id == s.id } ?: return@stepsFor
                    if (!cur.done) toggleDone(cur)
                }
                Countdown(this, steps).show()
            }
        }

        // Série validée : bouton plein et ligne teintée de la couleur d'accent
        val accent = Accent.primary(this)
        v.check.backgroundTintList = ColorStateList.valueOf(if (s.done) accent else android.graphics.Color.TRANSPARENT)
        v.check.iconTint = ColorStateList.valueOf(if (s.done) ContextCompat.getColor(this, CoreR.color.bg) else ContextCompat.getColor(this, CoreR.color.on_bg))
        v.row.setBackgroundColor(if (s.done) ColorUtils.setAlphaComponent(accent, 28) else android.graphics.Color.TRANSPARENT)
        v.check.setOnClickListener { sets.firstOrNull { it.id == s.id }?.let(::toggleDone) }
    }

    private fun bindFooter(v: ItemExFooterBinding, item: Item.Footer) {
        val w = workout ?: return
        v.addSet.setOnClickListener {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { store.addSet(w.id, item.order) }
                reload()
            }
        }
        v.guide.visibility = if (item.exercise.type == ExType.STRETCH) View.VISIBLE else View.GONE
        v.guide.setOnClickListener { guide(sets.filter { it.order == item.order && !it.done }) }
    }

    private fun addExercise() {
        val w = workout ?: return
        Dialogs.pickExercise(this, "Ajouter un exercice") { e ->
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { store.addExerciseToWorkout(w.id, e.id) }
                reload()
                b.list.post { b.list.scrollToPosition(adapter.itemCount - 1) }
            }
        }
    }

    companion object {
        const val EXTRA_ID = "id"

        /** « 40 kg × 10 », « × 12 (+5 kg) », « 45 s ». */
        fun describe(type: ExType, weight: Double, reps: Int, seconds: Int): String = when (type) {
            ExType.WEIGHT -> "${Fmt.num(weight)} × $reps"
            ExType.BODYWEIGHT -> "× $reps" + if (weight != 0.0) " (${Fmt.signedKg(weight)})" else ""
            ExType.DURATION, ExType.STRETCH -> Fmt.duration(seconds)
        }
    }
}
