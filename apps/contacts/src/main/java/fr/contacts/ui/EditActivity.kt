package fr.contacts.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.AccountRef
import fr.contacts.data.Accounts
import fr.contacts.data.Birthdays
import fr.contacts.data.Card
import fr.contacts.data.Field
import fr.contacts.data.GroupInfo
import fr.contacts.data.PhotoChange
import fr.contacts.data.Photos
import fr.contacts.data.Raw
import fr.contacts.data.Repo
import fr.contacts.data.Types
import fr.contacts.databinding.ActivityEditBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Création et modification d'un contact. Ouvert par l'app (Nouveau, Modifier) ou par les autres
 * apps : « Nouveau contact » (INSERT, avec numéro, e-mail… pré-remplis) et « Modifier » (EDIT).
 */
class EditActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditBinding
    private val app get() = App.instance

    private var contactId: Long? = null
    private var raw: Raw? = null
    private var before: Card? = null
    private var ids: Map<String, Long> = emptyMap()
    private var beforeGroups: Set<Long> = emptySet()
    private var account: AccountRef = AccountRef.LOCAL
    private var accounts: List<AccountRef> = emptyList()
    private var allGroups: List<GroupInfo> = emptyList()
    private val chosenGroups = HashSet<Long>()
    private var photo: PhotoChange = PhotoChange.None
    private var photoShown: Bitmap? = null
    private var displayName = ""
    private var snapshot: String? = null
    /** Ouvert par une autre app : on lui rend la main après l'enregistrement. */
    private var external = false

    // Champs
    private lateinit var prefix: TextInputEditText
    private lateinit var given: TextInputEditText
    private lateinit var middle: TextInputEditText
    private lateinit var family: TextInputEditText
    private lateinit var suffix: TextInputEditText
    private lateinit var nickname: TextInputEditText
    private lateinit var company: TextInputEditText
    private lateinit var title: TextInputEditText
    private lateinit var note: TextInputEditText
    private lateinit var phones: Multi
    private lateinit var emails: Multi
    private lateinit var addresses: Multi
    private lateinit var websites: Multi
    private lateinit var events: Multi
    private lateinit var groupChips: ChipGroup
    private lateinit var groupsBox: LinearLayout

    /** Choix de la photo : directement dans la Galerie de la suite si elle est installée, sinon Android propose les apps. */
    private val gallery = registerForActivityResult(object : ActivityResultContracts.GetContent() {
        override fun createIntent(context: Context, input: String): Intent {
            val i = super.createIntent(context, input)
            val galerie = runCatching { context.packageManager.getPackageInfo(GALERIE, 0) }.isSuccess
            return if (galerie) i.setPackage(GALERIE) else i
        }
    }) { uri -> uri?.let { usePhoto(it) } }
    private var cameraUri: Uri? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { usePhoto(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityEditBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.close.setOnClickListener { leave() }
        b.save.setOnClickListener { save() }
        b.photoBox.setOnClickListener { photoMenu() }
        b.account.setOnClickListener { chooseAccount() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        cameraUri = savedInstanceState?.getString("camera")?.let { Uri.parse(it) }
        buildForm()
        b.save.isEnabled = false
        lifecycleScope.launch { load() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        cameraUri?.let { outState.putString("camera", it.toString()) }
    }

    private suspend fun load() {
        val ctx = applicationContext
        val action = intent.action
        external = action == Intent.ACTION_INSERT || action == Intent.ACTION_EDIT || intent.getBooleanExtra(EXTRA_EXTERNAL, false)
        val id = intent.getLongExtra(EXTRA_ID, -1).takeIf { it >= 0 }
            ?: if (action == Intent.ACTION_EDIT) intent.data?.let { withContext(Dispatchers.IO) { Repo.resolve(ctx, it) } } else null
        val loaded = withContext(Dispatchers.IO) {
            val acc = runCatching { Accounts.writable(ctx) }.getOrDefault(listOf(AccountRef.LOCAL))
            val d = id?.let { runCatching { Repo.detail(ctx, it) }.getOrNull() }
            Triple(acc, d, d?.let { app.photo(it.photoUri) })
        }
        accounts = loaded.first
        val d = loaded.second
        if (id != null && (d == null || d.edit == null)) {
            Actions.toast(this, if (d == null) "Contact introuvable" else "Contact de la SIM : non modifiable"); finish(); return
        }
        val card: Card
        if (d != null) {
            contactId = d.id; raw = d.edit; account = d.edit!!.account
            before = d.editCard.copy(starred = d.starred).deepCopy()
            ids = d.editIds; beforeGroups = d.editGroups; chosenGroups += d.editGroups
            card = d.editCard.copy(starred = d.starred).deepCopy()
            displayName = d.name
            photoShown = loaded.third
            b.title.text = "Modifier"
        } else {
            account = accounts.firstOrNull { it.key == app.prefs.defaultAccount } ?: accounts.firstOrNull() ?: AccountRef.LOCAL
            card = Card()
            b.title.text = "Nouveau contact"
            b.account.visibility = View.VISIBLE
        }
        prefill(card)
        fill(card)
        b.accountValue.text = account.label()
        loadGroups()
        showPhoto()
        snapshot = state()
        b.save.isEnabled = true
    }

    private fun Card.deepCopy(): Card = copy(
        phones = ArrayList(phones), emails = ArrayList(emails), addresses = ArrayList(addresses),
        websites = ArrayList(websites), events = ArrayList(events), groups = ArrayList(groups),
    )

    /** Infos envoyées par l'app qui a demandé « Nouveau contact » ou « Ajouter à un contact ». */
    private fun prefill(c: Card) {
        val e = intent.extras ?: return
        e.getString(Insert.NAME)?.trim()?.takeIf { it.isNotEmpty() && c.given.isBlank() && c.family.isBlank() }?.let { n ->
            val words = n.split(Regex("\\s+"))
            if (words.size >= 2) { c.given = words.dropLast(1).joinToString(" "); c.family = words.last() } else c.given = n
        }
        fun phone(key: String, typeKey: String) = e.getString(key)?.takeIf { it.isNotBlank() }?.let {
            c.phones += Field(it.trim(), e.getInt(typeKey, Types.PHONE_MOBILE).takeIf { t -> t > 0 } ?: Types.PHONE_MOBILE)
        }
        phone(Insert.PHONE, Insert.PHONE_TYPE); phone(Insert.SECONDARY_PHONE, Insert.SECONDARY_PHONE_TYPE); phone(Insert.TERTIARY_PHONE, Insert.TERTIARY_PHONE_TYPE)
        fun email(key: String, typeKey: String) = e.getString(key)?.takeIf { it.isNotBlank() }?.let {
            c.emails += Field(it.trim(), e.getInt(typeKey, Types.EMAIL_HOME).takeIf { t -> t > 0 } ?: Types.EMAIL_HOME)
        }
        email(Insert.EMAIL, Insert.EMAIL_TYPE); email(Insert.SECONDARY_EMAIL, Insert.SECONDARY_EMAIL_TYPE); email(Insert.TERTIARY_EMAIL, Insert.TERTIARY_EMAIL_TYPE)
        e.getString(Insert.COMPANY)?.takeIf { it.isNotBlank() }?.let { c.company = it }
        e.getString(Insert.JOB_TITLE)?.takeIf { it.isNotBlank() }?.let { c.title = it }
        e.getString(Insert.NOTES)?.takeIf { it.isNotBlank() }?.let { c.note = listOf(c.note, it).filter { s -> s.isNotBlank() }.joinToString("\n") }
        e.getString(Insert.POSTAL)?.takeIf { it.isNotBlank() }?.let { c.addresses += Field(it, Types.POSTAL_HOME) }
        IntentCompat.getParcelableArrayListExtra(intent, Insert.DATA, ContentValues::class.java)?.forEach { v ->
            when (v.getAsString(ContactsContract.Data.MIMETYPE)) {
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> v.getAsString(ContactsContract.Data.DATA1)?.let {
                    c.phones += Field(it, v.getAsInteger(ContactsContract.Data.DATA2) ?: Types.PHONE_MOBILE, v.getAsString(ContactsContract.Data.DATA3))
                }
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE -> v.getAsString(ContactsContract.Data.DATA1)?.let {
                    c.emails += Field(it, v.getAsInteger(ContactsContract.Data.DATA2) ?: Types.EMAIL_HOME, v.getAsString(ContactsContract.Data.DATA3))
                }
            }
        }
    }

    // --- Formulaire ---

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, lines: Int = 1, into: LinearLayout = b.form): TextInputEditText {
        val til = TextInputLayout(this)
        til.hint = hint
        val et = TextInputEditText(til.context)
        et.inputType = type
        if (lines > 1) { et.minLines = 1; et.maxLines = lines; et.isSingleLine = false } else et.isSingleLine = true
        til.addView(et)
        into.addView(til, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); marginEnd = dp(8)
        })
        return et
    }

    private fun sectionTitle(icon: Int, text: String) {
        val t = TextView(this).apply {
            this.text = text
            setTextAppearance(R.style.L_Secondary)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
            compoundDrawablePadding = dp(12)
            compoundDrawableTintList = textColors
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(24), 0, dp(2))
        }
        b.form.addView(t)
    }

    private fun buildForm() {
        sectionTitle(R.drawable.ic_person, "Nom")
        given = field("Prénom")
        family = field("Nom")
        val more = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        prefix = field("Civilité (M., Mme, Dr…)", into = more)
        middle = field("Deuxième prénom", into = more)
        suffix = field("Suffixe (Jr…)", into = more)
        nickname = field("Surnom", into = more)
        val toggle = MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = "Autres champs du nom"
            setOnClickListener { more.visibility = View.VISIBLE; visibility = View.GONE }
        }
        b.form.addView(toggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        b.form.addView(more)
        moreName = { more.visibility = View.VISIBLE; toggle.visibility = View.GONE }

        phones = Multi(R.drawable.ic_call, "Téléphone", Types.PHONES, InputType.TYPE_CLASS_PHONE, "Numéro", "Ajouter un numéro", Types.PHONE_MOBILE)
        emails = Multi(R.drawable.ic_email, "E-mail", Types.EMAILS, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, "E-mail", "Ajouter un e-mail", Types.EMAIL_HOME)
        sectionTitle(R.drawable.ic_business, "Travail")
        company = field("Société")
        title = field("Poste")
        addresses = Multi(R.drawable.ic_place, "Adresse", Types.ADDRESSES,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            "Adresse", "Ajouter une adresse", Types.POSTAL_HOME, lines = 4)
        events = Multi(R.drawable.ic_cake, "Dates", Types.EVENTS, InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE,
            "JJ/MM/AAAA ou JJ/MM", "Ajouter une date", Types.EVENT_BIRTHDAY)
        websites = Multi(R.drawable.ic_web, "Site web", null, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, "Adresse du site", "Ajouter un site", Types.WEBSITE_HOMEPAGE)
        sectionTitle(R.drawable.ic_note, "Note")
        note = field("Note", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, lines = 6)
        groupsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        b.form.addView(groupsBox)
    }

    private var moreName: () -> Unit = {}

    private fun fill(c: Card) {
        given.setText(c.given.ifBlank { if (c.family.isBlank()) c.formatted else "" }); family.setText(c.family)
        prefix.setText(c.prefix); middle.setText(c.middle); suffix.setText(c.suffix); nickname.setText(c.nickname)
        if (listOf(c.prefix, c.middle, c.suffix, c.nickname).any { it.isNotBlank() }) moreName()
        company.setText(c.company); title.setText(c.title); note.setText(c.note)
        phones.set(c.phones); emails.set(c.emails); addresses.set(c.addresses); websites.set(c.websites)
        events.set(c.events.map { f -> Birthdays.parse(f.value)?.let { f.copy(value = Actions.dateInput(it)) } ?: f })
    }

    /** Une rubrique à plusieurs valeurs : numéros, e-mails, adresses, sites, dates. */
    private inner class Multi(
        icon: Int, label: String, val types: List<Pair<Int, String>>?, val inputType: Int, val hint: String, add: String, val defaultType: Int, val lines: Int = 1,
    ) {
        inner class Row(val root: LinearLayout, val edit: TextInputEditText, val typeBtn: MaterialButton?, var type: Int, var label: String?, val id: Long)

        val rows = ArrayList<Row>()
        private val box = LinearLayout(this@EditActivity).apply { orientation = LinearLayout.VERTICAL }

        init {
            sectionTitle(icon, label)
            b.form.addView(box)
            b.form.addView(MaterialButton(this@EditActivity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = add
                setIconResource(R.drawable.ic_add)
                setOnClickListener { addRow(null).edit.requestFocus() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        fun set(list: List<Field>) {
            box.removeAllViews(); rows.clear()
            list.forEach { addRow(it) }
        }

        fun addRow(f: Field?): Row {
            val line = LinearLayout(this@EditActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val til = TextInputLayout(this@EditActivity)
            til.hint = hint
            val et = TextInputEditText(til.context).apply {
                this.inputType = this@Multi.inputType
                if (lines > 1) { isSingleLine = false; maxLines = lines } else isSingleLine = true
                setText(f?.value.orEmpty())
            }
            til.addView(et)
            line.addView(til, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = dp(8) })
            val typeBtn = types?.let {
                MaterialButton(this@EditActivity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                    maxWidth = dp(120); isSingleLine = true
                }.also { line.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
            }
            val remove = ImageButton(this@EditActivity).apply {
                setImageResource(R.drawable.ic_close)
                contentDescription = "Retirer"
                val tv = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                setBackgroundResource(tv.resourceId)
            }
            line.addView(remove, LinearLayout.LayoutParams(dp(40), dp(48)))
            val row = Row(line, et, typeBtn, f?.type ?: defaultType, f?.label, f?.id ?: 0)
            typeBtn?.let { btn ->
                fun show() { btn.text = Types.label(types, Field("", row.type, row.label)) }
                show()
                btn.setOnClickListener {
                    PopupMenu(this@EditActivity, btn).apply {
                        types.forEachIndexed { i, (t, l) -> menu.add(0, i, i, l).setOnMenuItemClickListener { row.type = t; row.label = null; show(); true } }
                        menu.add(0, types.size, types.size, "Personnalisé…").setOnMenuItemClickListener {
                            Dialogs.text(this@EditActivity, "Libellé", row.label.orEmpty(), "OK") { l ->
                                if (l.isNotBlank()) { row.type = Types.CUSTOM; row.label = l; show() }
                            }
                            true
                        }
                    }.show()
                }
            }
            remove.setOnClickListener { box.removeView(line); rows.remove(row) }
            rows += row
            box.addView(line)
            return row
        }

        fun values(): List<Field> = rows.mapNotNull { r ->
            val v = r.edit.text.toString().trim()
            if (v.isEmpty()) null else Field(v, r.type, if (r.type == Types.CUSTOM) r.label else null, r.id)
        }
    }

    // --- Compte et groupes ---

    private fun chooseAccount() {
        if (contactId != null || accounts.size < 2) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Enregistrer dans")
            .setSingleChoiceItems(accounts.map { it.label() }.toTypedArray(), accounts.indexOf(account)) { d, i ->
                d.dismiss()
                if (accounts[i] != account) { account = accounts[i]; b.accountValue.text = account.label(); chosenGroups.clear(); loadGroups() }
            }
            .show()
    }

    private fun loadGroups() {
        val ctx = applicationContext
        lifecycleScope.launch {
            allGroups = withContext(Dispatchers.IO) { Repo.groups(ctx) }.filter { it.account == account && !it.readOnly }
            groupsBox.removeAllViews()
            if (allGroups.isEmpty()) return@launch
            sectionTitle(R.drawable.ic_label, "Groupes").also {
                // sectionTitle ajoute au formulaire : on le déplace dans la boîte des groupes.
                val t = b.form.getChildAt(b.form.childCount - 1); b.form.removeView(t); groupsBox.addView(t)
            }
            groupChips = ChipGroup(this@EditActivity)
            allGroups.forEach { g ->
                val chip = Chip(this@EditActivity)
                chip.setChipDrawable(ChipDrawable.createFromAttributes(this@EditActivity, null, 0, com.google.android.material.R.style.Widget_Material3_Chip_Filter))
                chip.text = g.title
                chip.isCheckable = true
                chip.isChecked = g.id in chosenGroups
                chip.setOnCheckedChangeListener { _, on -> if (on) chosenGroups += g.id else chosenGroups -= g.id }
                groupChips.addView(chip)
            }
            groupsBox.addView(groupChips)
        }
    }

    // --- Photo ---

    private fun photoMenu() {
        val items = buildList {
            add("Choisir une image")
            add("Prendre une photo")
            if (photoShown != null) add("Retirer la photo")
        }
        MaterialAlertDialogBuilder(this).setTitle("Photo").setItems(items.toTypedArray()) { _, i ->
            when (items[i]) {
                "Choisir une image" -> runCatching { gallery.launch("image/*") }.onFailure { Actions.toast(this, "Aucune galerie") }
                "Prendre une photo" -> takePhoto()
                else -> { photo = PhotoChange.Remove; photoShown = null; showPhoto() }
            }
        }.show()
    }

    private fun takePhoto() {
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        val file = File(dir, "capture.jpg")
        val uri = FileProvider.getUriForFile(this, "fr.contacts.files", file)
        cameraUri = uri
        runCatching { camera.launch(uri) }.onFailure { Actions.toast(this, "Aucun appareil photo") }
    }

    private fun usePhoto(uri: Uri) {
        val ctx = applicationContext
        lifecycleScope.launch {
            val jpeg = withContext(Dispatchers.IO) { Photos.prepare(ctx, uri) }
            if (jpeg == null) { Actions.toast(this@EditActivity, "Image illisible"); return@launch }
            photo = PhotoChange.Set(jpeg)
            photoShown = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            showPhoto()
        }
    }

    private fun showPhoto() {
        val n = given.text.toString().ifBlank { family.text.toString() }.ifBlank { displayName }
        b.avatar.set(n.ifBlank { null }, contactId?.toString() ?: "new", photoShown)
    }

    // --- Enregistrement ---

    private fun collect(): Card? {
        val evs = ArrayList<Field>()
        for (r in events.rows) {
            val v = r.edit.text.toString().trim()
            if (v.isEmpty()) continue
            val d = Birthdays.parse(v)
            if (d == null) { r.edit.error = "Date attendue : 14/03/1985 ou 14/03"; r.edit.requestFocus(); return null }
            evs += Field(Birthdays.format(d), r.type, if (r.type == Types.CUSTOM) r.label else null, r.id)
        }
        return Card(
            prefix = prefix.text.toString().trim(), given = given.text.toString().trim(), middle = middle.text.toString().trim(),
            family = family.text.toString().trim(), suffix = suffix.text.toString().trim(), nickname = nickname.text.toString().trim(),
            company = company.text.toString().trim(), title = title.text.toString().trim(), note = note.text.toString().trim(),
            phones = ArrayList(phones.values()), emails = ArrayList(emails.values()), addresses = ArrayList(addresses.values()),
            websites = ArrayList(websites.values()), events = evs, starred = before?.starred ?: false,
            // Nom complet d'origine gardé tant que les parties restent vides.
            formatted = before?.formatted.orEmpty(),
        )
    }

    /** État du formulaire, pour savoir s'il y a des modifications à perdre. */
    private fun state(): String = listOf(
        prefix, given, middle, family, suffix, nickname, company, title, note,
    ).joinToString("|") { it.text.toString() } + listOf(phones, emails, addresses, websites, events).joinToString("|") { m ->
        m.rows.joinToString(",") { "${it.edit.text}:${it.type}:${it.label}" }
    } + chosenGroups.sorted() + account.key + (photo !is PhotoChange.None)

    private fun leave() {
        if (snapshot == null || snapshot == state()) { finish(); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Abandonner les modifications ?")
            .setNegativeButton("Continuer", null)
            .setPositiveButton("Abandonner") { _, _ -> finish() }
            .show()
    }

    private fun save() {
        val card = collect() ?: return
        if (card.displayName().isBlank()) { Actions.toast(this, "Ajoute au moins un nom, un numéro ou un e-mail"); return }
        b.save.isEnabled = false
        val ctx = applicationContext
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { Repo.save(ctx, raw, account, card, before, ids, chosenGroups.toSet(), beforeGroups, photo) }.getOrNull()
            }
            if (id == null) { b.save.isEnabled = true; Actions.toast(this@EditActivity, "Enregistrement impossible"); return@launch }
            when {
                external -> setResult(RESULT_OK, Intent().setData(android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)))
                contactId == null -> startActivity(DetailActivity.intent(this@EditActivity, id))
            }
            finish()
        }
    }

    companion object {
        private const val GALERIE = "fr.galerie"
        private const val EXTRA_ID = "id"
        const val EXTRA_EXTERNAL = "external"

        /** Modifier un contact. */
        fun intent(ctx: Context, id: Long): Intent = Intent(ctx, EditActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
