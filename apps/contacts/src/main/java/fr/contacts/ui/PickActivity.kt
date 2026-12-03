package fr.contacts.ui

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Bundle

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone as CPhone
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.Names
import fr.contacts.data.Phone
import fr.contacts.data.Photos
import fr.contacts.data.Repo
import fr.contacts.data.Types
import fr.contacts.databinding.ActivityListBinding
import fr.contacts.databinding.ItemContactBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Choix pour une autre app : un contact, un numéro ou un e-mail (PICK, GET_CONTENT), ou le contact
 * auquel ajouter une info (INSERT_OR_EDIT, avec « Créer un contact » en tête).
 */
class PickActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val app get() = App.instance
    private enum class Mode { CONTACT, PHONE, EMAIL, ADD }

    private class Item(val title: String, val subtitle: String?, val key: String, val photo: String?, val result: () -> Unit)

    private var mode = Mode.CONTACT
    private var all: List<Item> = emptyList()
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.back.setOnClickListener { setResult(RESULT_CANCELED); finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.search.visibility = View.VISIBLE
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = show()
        })
        lifecycleScope.launch {
            val type = intent.type ?: intent.data?.let { runCatching { contentResolver.getType(it) }.getOrNull() }.orEmpty()
            mode = when {
                intent.action == Intent.ACTION_INSERT_OR_EDIT -> Mode.ADD
                type.contains("phone") -> Mode.PHONE
                type.contains("email") -> Mode.EMAIL
                else -> Mode.CONTACT
            }
            b.title.text = when (mode) {
                Mode.PHONE -> "Choisir un numéro"
                Mode.EMAIL -> "Choisir un e-mail"
                Mode.ADD -> "Ajouter à un contact"
                Mode.CONTACT -> "Choisir un contact"
            }
            all = withContext(Dispatchers.IO) { runCatching { load() }.getOrDefault(emptyList()) }
            show()
        }
    }

    private fun finishWith(uri: Uri) {
        setResult(RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        finish()
    }

    /** « Ajouter à un contact » : la fiche s'ouvre avec les infos reçues, et rend la réponse à l'app d'origine. */
    private fun openEditor(contactId: Long?) {
        val i = Intent(this, EditActivity::class.java).putExtras(intent.extras ?: Bundle())
            .putExtra(EditActivity.EXTRA_EXTERNAL, true).addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)
        if (contactId != null) i.putExtra("id", contactId)
        startActivity(i)
        finish()
    }

    private fun load(): List<Item> {
        val ctx = applicationContext
        return when (mode) {
            Mode.CONTACT, Mode.ADD -> {
                val contacts = Repo.list(ctx, app.prefs.familyFirst, app.prefs.sortByFamily).filter { mode == Mode.CONTACT || !it.sim }
                val items = contacts.map { c ->
                    Item(c.name, c.numbers.firstOrNull()?.let { Phone.display(it) }, c.lookupKey.ifEmpty { c.name }, c.photo) {
                        if (mode == Mode.ADD) openEditor(c.id) else finishWith(Photos.lookupUri(c.id, c.lookupKey))
                    }
                }
                if (mode == Mode.ADD) listOf(Item("Créer un contact", null, "new", null) { openEditor(null) }) + items else items
            }
            Mode.PHONE -> ctx.contentResolver.query(CPhone.CONTENT_URI,
                arrayOf(CPhone._ID, CPhone.DISPLAY_NAME_PRIMARY, CPhone.NUMBER, CPhone.TYPE, CPhone.LABEL, CPhone.PHOTO_THUMBNAIL_URI, CPhone.LOOKUP_KEY),
                null, null, "${CPhone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val number = c.getString(2) ?: continue
                        val label = Types.label(Types.PHONES, fr.contacts.data.Field("", c.getInt(3), c.getString(4)))
                        add(Item(c.getString(1) ?: number, "${Phone.display(number)} · $label", c.getString(6) ?: number, c.getString(5)) {
                            finishWith(ContentUris.withAppendedId(CPhone.CONTENT_URI, id))
                        })
                    }
                }
            }.orEmpty()
            Mode.EMAIL -> ctx.contentResolver.query(Email.CONTENT_URI,
                arrayOf(Email._ID, Email.DISPLAY_NAME_PRIMARY, Email.ADDRESS, Email.PHOTO_THUMBNAIL_URI, Email.LOOKUP_KEY),
                null, null, "${Email.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val address = c.getString(2) ?: continue
                        add(Item(c.getString(1) ?: address, address, c.getString(4) ?: address, c.getString(3)) {
                            finishWith(ContentUris.withAppendedId(Email.CONTENT_URI, id))
                        })
                    }
                }
            }.orEmpty()
        }
    }

    private fun show() {
        val q = b.search.text.toString().trim()
        val digits = q.filter { it.isDigit() }
        val list = if (q.isEmpty()) all else all.filter { it.key == "new" || Names.matches(it.title, q) ||
            (digits.length >= 2 && it.subtitle?.filter(Char::isDigit)?.contains(digits) == true) || (q.length >= 3 && it.subtitle?.contains(q, true) == true) }
        adapter.submit(list)
        b.empty.text = if (q.isEmpty()) "Aucun contact." else "Aucun résultat."
        b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<Item> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Item>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemContactBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val it = items[position]
            h.key = it.key
            h.v.name.text = it.title
            h.v.subtitle.text = it.subtitle
            h.v.subtitle.visibility = if (it.subtitle == null) View.GONE else View.VISIBLE
            h.v.badge.visibility = if (it.key == "new") View.VISIBLE else View.GONE
            h.v.badge.setImageResource(R.drawable.ic_person_add)
            h.v.avatar.set(if (it.key == "new") null else it.title, it.key, null)
            it.photo?.let { uri ->
                lifecycleScope.launch {
                    val bm = withContext(Dispatchers.IO) { app.photo(uri) }
                    if (h.key == it.key) h.v.avatar.set(it.title, it.key, bm)
                }
            }
            h.v.root.setOnClickListener { _ -> it.result() }
        }

        inner class H(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            var key: String? = null
        }
    }

}
