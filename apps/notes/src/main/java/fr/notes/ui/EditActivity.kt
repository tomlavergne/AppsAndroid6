package fr.notes.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.CompoundButtonCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.res.ColorStateList
import fr.notes.App
import fr.notes.R
import fr.notes.data.Note
import fr.notes.data.NoteText
import fr.notes.data.NoteText.Item
import fr.notes.databinding.ActivityEditBinding
import fr.notes.databinding.ItemCheckBinding
import fr.suite.core.ui.Accent
import fr.suite.core.ui.R as UiR

/**
 * Une note : titre et texte, ou liste à cocher. Tout est enregistré au fil de la frappe (pas de bouton).
 * Une note laissée vide n'est pas gardée.
 */
class EditActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditBinding
    private val db get() = App.instance.db
    private lateinit var note: Note
    private var items = mutableListOf<Item>()

    /** À enregistrer ; [touched] : le contenu a changé (la date de modification avance). */
    private var dirty = false
    private var touched = false
    private var filling = false

    private val handler = Handler(Looper.getMainLooper())
    private val saver = Runnable { save() }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityEditBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        // La base fait foi : les champs ne gardent pas leur propre état.
        b.title.isSaveEnabled = false
        b.body.isSaveEnabled = false

        val id = savedInstanceState?.getLong("id") ?: intent.getLongExtra(EXTRA_ID, 0)
        val now = System.currentTimeMillis()
        note = db.note(id) ?: Note(
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            body = intent.getStringExtra(EXTRA_TEXT).orEmpty(),
            checklist = intent.getBooleanExtra(EXTRA_CHECKLIST, false),
            created = now, updated = now,
        )
        if (note.id == 0L && !note.isEmpty) { dirty = true; touched = true } // texte partagé : gardé tel quel

        fill()
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = changed()
        }
        b.title.addTextChangedListener(watcher)
        b.body.addTextChangedListener(watcher)
        b.title.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_NEXT) return@setOnEditorActionListener false
            if (note.checklist) focusItem(if (items.isEmpty()) addItem(0) else 0) else b.body.requestFocus()
            true
        }
        b.back.setOnClickListener { finish() }
        b.pin.setOnClickListener { note = note.copy(pinned = !note.pinned); dirty = true; save(); showPin() }
        b.color.setOnClickListener { chooseColor() }
        b.mode.setOnClickListener { switchMode() }
        b.more.setOnClickListener { menu(it) }
        b.addItem.setOnClickListener { focusItem(addItem(items.count { !it.checked })) }

        if (savedInstanceState == null && note.id == 0L) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (note.checklist) focusItem(0) else b.body.requestFocus()
        }
        // Le titre reste visible à l'ouverture, même petit écran et clavier ouvert.
        b.scroll.post { b.scroll.scrollTo(0, 0) }
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) currentFocus?.let { v ->
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        }
        save()
        // Une note vidée de tout son texte disparaît.
        if (isFinishing && note.id != 0L && current().isEmpty) {
            db.delete(note.id)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        save()
        outState.putLong("id", note.id)
    }

    // --- Affichage ---

    private fun fill() {
        filling = true
        b.title.setText(note.title)
        if (note.checklist) {
            items = NoteText.items(note.body).toMutableList()
            if (items.isEmpty()) items.add(Item("", false))
        } else {
            b.body.setText(note.body)
        }
        filling = false
        showMode()
        showPin()
        showColor()
        showEdited()
    }

    private fun showMode() {
        b.body.visibility = if (note.checklist) View.GONE else View.VISIBLE
        b.items.visibility = if (note.checklist) View.VISIBLE else View.GONE
        b.addItem.visibility = b.items.visibility
        b.mode.setIconResource(if (note.checklist) R.drawable.ic_text else R.drawable.ic_checklist)
        b.mode.contentDescription = if (note.checklist) "Texte simple" else "Liste à cocher"
        if (note.checklist) buildItems()
    }

    private fun showPin() {
        b.pin.setIconResource(if (note.pinned) R.drawable.ic_pin else R.drawable.ic_pin_off)
        b.pin.contentDescription = if (note.pinned) "Désépingler" else "Épingler"
    }

    private fun fg() = NoteColors.of(note.color).fg(this)

    private fun showColor() {
        val c = NoteColors.of(note.color)
        val fg = c.fg(this)
        val hint = ColorUtils.setAlphaComponent(fg, 0x88)
        b.root.setBackgroundColor(c.bg(this))
        listOf(b.title, b.body).forEach { it.setTextColor(fg); it.setHintTextColor(hint) }
        listOf(b.back, b.pin, b.color, b.mode, b.more).forEach { it.iconTint = ColorStateList.valueOf(fg) }
        b.addItem.setTextColor(fg)
        b.addItem.iconTint = ColorStateList.valueOf(fg)
        b.edited.setTextColor(ColorUtils.setAlphaComponent(fg, 0xAA))
        if (note.checklist) buildItems()
    }

    private fun showEdited() {
        b.edited.visibility = if (note.id == 0L) View.INVISIBLE else View.VISIBLE
        val t = note.updated
        val time = DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_TIME)
        b.edited.text = when {
            DateUtils.isToday(t) -> "Modifiée à $time"
            else -> "Modifiée le " + DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        }
    }

    // --- Liste à cocher ---

    /** Reconstruit les lignes de la liste (peu d'éléments : pas besoin d'une RecyclerView). */
    private fun buildItems() {
        filling = true
        b.items.removeAllViews()
        val fg = fg()
        items.forEach { item ->
            val r = ItemCheckBinding.inflate(layoutInflater, b.items, false)
            r.text.isSaveEnabled = false
            r.box.isSaveEnabled = false
            r.text.setText(item.text)
            r.box.isChecked = item.checked
            CompoundButtonCompat.setButtonTintList(r.box, ColorStateList.valueOf(fg))
            r.text.setTextColor(if (item.checked) ColorUtils.setAlphaComponent(fg, 0x88) else fg)
            r.text.setHintTextColor(ColorUtils.setAlphaComponent(fg, 0x66))
            r.text.paintFlags = if (item.checked) r.text.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            else r.text.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            r.remove.iconTint = ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 0xAA))
            val row = r.root
            fun index() = b.items.indexOfChild(row)
            r.box.setOnClickListener {
                items = NoteText.toggle(items, index()).toMutableList()
                touch()
                buildItems()
            }
            r.remove.setOnClickListener {
                val i = index()
                items.removeAt(i)
                touch()
                buildItems()
                if (items.isNotEmpty()) focusItem((i - 1).coerceAtLeast(0))
            }
            r.text.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (filling) return
                    val i = index()
                    if (i >= 0) items[i] = items[i].copy(text = s.toString().replace('\n', ' '))
                    changed()
                }
            })
            // Entrée (touche « Suivant » du clavier) : un nouvel élément juste en dessous.
            r.text.setOnEditorActionListener { _, action, ev ->
                if (ev == null && action == EditorInfo.IME_ACTION_NEXT) { focusItem(addItem(index() + 1)); true } else false
            }
            r.text.setOnKeyListener { _, code, ev ->
                // Touche Entrée envoyée en appui puis relâche : une seule ligne, et le relâché ne déplace pas le curseur.
                if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) focusItem(addItem(index() + 1))
                    true
                // Effacer dans un élément vide : il disparaît, on remonte au précédent.
                } else if (code == KeyEvent.KEYCODE_DEL && ev.action == KeyEvent.ACTION_DOWN && r.text.text.isEmpty() && items.size > 1) {
                    val i = index()
                    items.removeAt(i)
                    touch()
                    buildItems()
                    focusItem((i - 1).coerceAtLeast(0))
                    true
                } else false
            }
            b.items.addView(row)
        }
        filling = false
    }

    /** Ajoute un élément vide à la position [at] et renvoie sa position. */
    private fun addItem(at: Int): Int {
        val i = at.coerceIn(0, items.size)
        items.add(i, Item("", false))
        touch()
        buildItems()
        return i
    }

    private fun focusItem(i: Int) {
        val row = b.items.getChildAt(i) ?: return
        val t = row.findViewById<EditText>(R.id.text)
        t.requestFocus()
        t.setSelection(t.text.length)
    }

    private fun switchMode() {
        val cur = current()
        note = if (note.checklist) {
            cur.copy(checklist = false, body = NoteText.toText(cur.body))
        } else {
            cur.copy(checklist = true, body = NoteText.toChecklist(cur.body))
        }
        touch()
        fill()
        save()
    }

    // --- Enregistrement ---

    private fun current(): Note = note.copy(
        title = b.title.text.toString(),
        body = if (note.checklist) NoteText.body(items) else b.body.text.toString(),
    )

    private fun changed() {
        if (filling) return
        touch()
    }

    private fun touch() {
        dirty = true
        touched = true
        handler.removeCallbacks(saver)
        handler.postDelayed(saver, 600)
    }

    private fun save() {
        handler.removeCallbacks(saver)
        if (!dirty) return
        var cur = current()
        if (cur.id == 0L && cur.isEmpty) return
        if (touched) cur = cur.copy(updated = System.currentTimeMillis())
        val id = db.save(cur)
        note = cur.copy(id = id)
        dirty = false
        touched = false
        showEdited()
    }

    // --- Couleur ---

    private fun chooseColor() {
        val size = (48 * resources.displayMetrics.density).toInt()
        val gap = (12 * resources.displayMetrics.density).toInt()
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap * 3, gap * 2, gap * 3, 0)
        }
        var dialog: AlertDialog? = null
        NoteColors.all.chunked(3).forEach { rowColors ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
            rowColors.forEach { c ->
                val dot = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c.bg(this@EditActivity))
                        setStroke(
                            (2 * resources.displayMetrics.density).toInt(),
                            ContextCompat.getColor(this@EditActivity, if (c.key == note.color) UiR.color.on_bg else UiR.color.outline),
                        )
                    }
                    contentDescription = c.label
                    setOnClickListener {
                        note = note.copy(color = c.key)
                        dirty = true
                        save()
                        showColor()
                        dialog?.dismiss()
                    }
                }
                if (c.key == note.color) dot.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ColorStateList.valueOf(c.fg(this@EditActivity))
                }, FrameLayout.LayoutParams(size / 2, size / 2, Gravity.CENTER))
                row.addView(dot, LinearLayout.LayoutParams(size, size).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) })
            }
            grid.addView(row)
        }
        dialog = MaterialAlertDialogBuilder(this).setTitle("Couleur").setView(grid).setNegativeButton("Fermer", null).show()
    }

    // --- Menu ---

    private fun taskIntent(title: String, text: String) = Intent(ACTION_ADD_TASK).setPackage(TACHES)
        .putExtra(Intent.EXTRA_TITLE, title).putExtra(Intent.EXTRA_TEXT, text)

    private val hasTaches get() = packageManager.resolveActivity(taskIntent("", ""), 0) != null

    private fun menu(anchor: View) {
        val cur = current()
        val links = NoteText.links(cur.title + "\n" + cur.body)
        val p = PopupMenu(this, anchor)
        p.menu.add(0, 1, 0, if (note.archived) "Désarchiver" else "Archiver")
        p.menu.add(0, 2, 1, "Partager")
        if (hasTaches) p.menu.add(0, 3, 2, "Créer une tâche")
        if (links.isNotEmpty()) p.menu.add(0, 4, 3, if (links.size == 1) "Ouvrir le lien" else "Ouvrir un lien")
        p.menu.add(0, 5, 4, "Supprimer")
        p.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> archive()
                2 -> share()
                3 -> createTask()
                4 -> openLink(links)
                5 -> trash()
            }
            true
        }
        p.show()
    }

    private fun archive() {
        val cur = current()
        if (cur.id == 0L && cur.isEmpty) { finish(); return }
        note = cur.copy(archived = !note.archived)
        dirty = true
        save()
        if (note.archived) moved(MOVED_ARCHIVE, "Note archivée")
        else Toast.makeText(this, "Note remise avec les autres", Toast.LENGTH_SHORT).show()
    }

    private fun trash() {
        val cur = current()
        if (cur.id == 0L && cur.isEmpty) { finish(); return }
        note = cur.copy(trashedAt = System.currentTimeMillis())
        dirty = true
        save()
        moved(MOVED_TRASH, "Note mise à la corbeille")
    }

    /** L'écran des notes propose « Annuler » ; ailleurs (archives), un simple message. */
    private fun moved(how: String, message: String) {
        if (callingActivity != null) setResult(RESULT_OK, Intent().putExtra(EXTRA_ID, note.id).putExtra(EXTRA_MOVED, how))
        else Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun share() {
        val cur = current()
        if (cur.isEmpty) { Toast.makeText(this, "La note est vide.", Toast.LENGTH_SHORT).show(); return }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, NoteText.share(cur))
        if (cur.title.isNotBlank()) send.putExtra(Intent.EXTRA_SUBJECT, cur.title.trim())
        startActivity(Intent.createChooser(send, "Partager la note"))
    }

    /** Toute la note, ou (liste) un de ses éléments à faire. */
    private fun createTask() {
        val cur = current()
        if (cur.isEmpty) { Toast.makeText(this, "La note est vide.", Toast.LENGTH_SHORT).show(); return }
        val open = if (cur.checklist) NoteText.items(cur.body).filter { !it.checked && it.text.isNotBlank() } else emptyList()
        if (open.isEmpty()) { sendTask(NoteText.label(cur), wholeText(cur)); return }
        val choices = arrayOf("Toute la note") + open.map { it.text }
        MaterialAlertDialogBuilder(this)
            .setTitle("Créer une tâche")
            .setItems(choices) { _, i -> if (i == 0) sendTask(NoteText.label(cur), wholeText(cur)) else sendTask(open[i - 1].text, "") }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Note de la tâche : le texte de la note, sauf s'il se résume au titre de la tâche. */
    private fun wholeText(n: Note): String {
        val text = NoteText.share(n)
        return if (text.trim() == NoteText.label(n)) "" else text
    }

    private fun sendTask(title: String, text: String) {
        try {
            startActivity(taskIntent(title.take(200), text))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "L'app Tâches n'est pas installée.", Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "L'app Tâches refuse la demande.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openLink(links: List<String>) {
        fun go(url: String) = try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Aucune app pour ouvrir ce lien.", Toast.LENGTH_SHORT).show()
        }
        if (links.size == 1) { go(links[0]); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Ouvrir un lien")
            .setItems(links.toTypedArray()) { _, i -> go(links[i]) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_CHECKLIST = "checklist"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_SAVE_NOW = "save_now"
        const val EXTRA_MOVED = "moved"
        const val MOVED_TRASH = "trash"
        const val MOVED_ARCHIVE = "archive"

        /** Ouvre la fiche d'une nouvelle tâche dans l'app Tâches (réservé aux apps de la suite). */
        const val ACTION_ADD_TASK = "fr.taches.action.ADD"
        const val TACHES = "fr.taches"
    }
}
