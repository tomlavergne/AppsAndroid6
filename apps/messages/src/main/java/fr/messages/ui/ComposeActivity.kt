package fr.messages.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import fr.messages.App
import fr.messages.data.Phone
import fr.messages.data.Suggestion
import fr.messages.data.Threads
import fr.messages.databinding.ActivityComposeBinding
import fr.messages.databinding.ItemRowBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Nouveau message : choix des destinataires (contacts ou numéros tapés). Reçoit aussi les liens
 * sms:/smsto: des autres apps et les partages (texte, photo, vidéo, audio).
 */
class ComposeActivity : AppCompatActivity() {
    private lateinit var b: ActivityComposeBinding
    private val app get() = App.instance
    private val recipients = ArrayList<String>()
    private val adapter = SuggestionAdapter { add(it.number) }
    private var search: Job? = null
    private var sharedText: String? = null
    private var sharedFiles: List<Uri> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)

        // Lien sms:06…?body=… : on va directement à la conversation.
        val data = intent.data
        if ((intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_VIEW) && data != null) {
            val to = Phone.fromUri(data.schemeSpecificPart.orEmpty())
            val body = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: data.schemeSpecificPart?.substringAfter("?body=", "")?.takeIf { it.isNotEmpty() }
            if (to.isNotEmpty()) {
                startActivity(ThreadActivity.forAddresses(this, to, body))
                finish()
                return
            }
            sharedText = body
        }

        b = ActivityComposeBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        b.toolbar.setNavigationOnClickListener { finish() }
        if (intent.action == Intent.ACTION_SEND) {
            b.toolbar.title = "Envoyer à…"
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(EXTRA_FORWARD)
            stream()?.let { copyShared(it) }
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.query.doAfterTextChanged { suggest(it?.toString().orEmpty()) }
        b.query.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_DONE || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                val t = b.query.text.toString()
                when {
                    Phone.isDialable(t) -> add(t.trim())
                    adapter.items.isNotEmpty() -> add(adapter.items[0].number)
                    recipients.isNotEmpty() -> next()
                }
                true
            } else false
        }
        b.next.setOnClickListener { next() }
        suggest("")
        b.query.requestFocus()
    }

    @Suppress("DEPRECATION")
    private fun stream(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    /** Le fichier partagé est copié tout de suite : l'autorisation de le lire ne dure pas. */
    private fun copyShared(uri: Uri) {
        val ctx = applicationContext
        val mime = intent.type ?: contentResolver.getType(uri)
        lifecycleScope.launch {
            sharedFiles = withContext(Dispatchers.IO) {
                runCatching {
                    val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "bin"
                    val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
                    val f = File(dir, "partage-${System.currentTimeMillis()}.$ext")
                    ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
                    listOf(Uri.fromFile(f))
                }.getOrDefault(emptyList())
            }
        }
    }

    private fun suggest(q: String) {
        search?.cancel()
        val ctx = applicationContext
        search = lifecycleScope.launch {
            delay(120)
            val list = withContext(Dispatchers.IO) {
                if (q.isBlank()) recent(ctx) else app.contacts.suggest(q)
            }
            val typed = q.trim()
            adapter.items = if (Phone.isDialable(typed) && list.none { Phone.same(it.number, typed) })
                listOf(Suggestion("Envoyer à ${Phone.display(typed)}", typed, "Numéro saisi")) + list
            else list
        }
    }

    /** Sans saisie : les correspondants des conversations récentes. */
    private fun recent(ctx: Context): List<Suggestion> =
        Threads.conversations(ctx).asSequence().filter { !it.isGroup && it.addresses.isNotEmpty() }.take(30)
            .map { val a = it.addresses[0]; Suggestion(app.contacts.name(a), a, "Récent") }.toList()

    private fun add(number: String) {
        if (recipients.any { Phone.same(it, number) }) return
        recipients += number
        val chip = Chip(this).apply {
            text = number
            isCloseIconVisible = true
            setOnCloseIconClickListener { recipients.remove(number); b.recipients.removeView(this); updateNext() }
        }
        b.recipients.addView(chip, b.recipients.childCount - 1)
        lifecycleScope.launch {
            chip.text = withContext(Dispatchers.IO) { app.contacts.name(number) }
        }
        b.query.setText("")
        updateNext()
    }

    private fun updateNext() {
        b.next.isEnabled = recipients.isNotEmpty()
        b.next.text = if (recipients.size > 1) "Écrire à ${recipients.size} personnes (MMS de groupe)" else "Écrire le message"
    }

    private fun next() {
        if (recipients.isEmpty()) return
        startActivity(ThreadActivity.forAddresses(this, recipients.toList(), sharedText, sharedFiles))
        finish()
    }

    private class SuggestionAdapter(private val onClick: (Suggestion) -> Unit) : RecyclerView.Adapter<SuggestionAdapter.VH>() {
        class VH(val b: ItemRowBinding) : RecyclerView.ViewHolder(b.root)

        var items: List<Suggestion> = emptyList()
            set(v) {
                field = v
                @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
            }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: VH, position: Int) {
            val s = items[position]
            h.b.rowTitle.text = s.name
            h.b.rowSubtitle.text = Phone.display(s.number) + if (s.label.isNotBlank()) " · " + s.label else ""
            h.itemView.setOnClickListener { onClick(s) }
        }
    }

    companion object {
        private const val EXTRA_FORWARD = "forward"

        fun newMessage(ctx: Context) = Intent(ctx, ComposeActivity::class.java)

        /** Transférer un texte : choisir les destinataires, le texte est prérempli. */
        fun forward(ctx: Context, text: String) =
            Intent(ctx, ComposeActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    }
}
