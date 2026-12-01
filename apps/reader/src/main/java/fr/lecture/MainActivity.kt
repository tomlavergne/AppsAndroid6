package fr.lecture

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.lecture.data.Book
import fr.lecture.databinding.ActivityMainBinding
import fr.lecture.reader.ReaderActivity
import fr.lecture.ui.HomeFragment
import fr.lecture.ui.LibraryFragment
import fr.lecture.ui.NotesFragment
import fr.lecture.ui.SettingsFragment
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Écran principal : quatre onglets (Accueil, Bibliothèque, Notes, Réglages). */
class MainActivity : AppCompatActivity() {
    /** Onglet qui veut traiter la touche Retour lui-même (recherche ouverte, auteur affiché…). */
    interface Tab {
        fun onBack(): Boolean = false
    }

    lateinit var b: ActivityMainBinding
        private set
    private val app get() = App.instance

    private val tabs = linkedMapOf(
        R.id.nav_home to "home",
        R.id.nav_library to "library",
        R.id.nav_notes to "notes",
        R.id.nav_settings to "settings",
    )

    /** Choix d'un dossier de livres (sélecteur du système, carte SD comprise). */
    private val pickFolder = registerForActivityResult(OpenTree()) { uri ->
        uri ?: return@registerForActivityResult
        app.library.addFolder(uri)
        rescan()
        (supportFragmentManager.findFragmentByTag("settings") as? SettingsFragment)?.renderFolders()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (id, tag) -> if (fm.findFragmentByTag(tag) == null) tx.add(R.id.tabs, createTab(id), tag) }
        tx.commitNow()

        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_home
        b.bottomNav.selectedItemId = start
        showTab(start)
        onBackPressedDispatcher.addCallback(this, back)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.library.scanning.collect { on ->
                    b.scanning.visibility = if (on) View.VISIBLE else View.INVISIBLE
                    if (!on) app.covers.forgetMissing()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Livres ajoutés depuis le PC, position mise à jour par le lecteur…
        rescan()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    fun rescan() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { app.userData.reload() }
            app.library.scan()
        }
    }

    fun chooseFolder() {
        runCatching { pickFolder.launch(null) }
    }

    // ---------------------------------------------------------------- onglets

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_library -> LibraryFragment()
        R.id.nav_notes -> NotesFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> HomeFragment()
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    fun openTab(id: Int) {
        b.bottomNav.selectedItemId = id
    }

    private fun currentTab(): Fragment? = supportFragmentManager.findFragmentByTag(tabs[b.bottomNav.selectedItemId])

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                (currentTab() as? Tab)?.onBack() == true -> {}
                b.bottomNav.selectedItemId != R.id.nav_home -> openTab(R.id.nav_home)
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
    }

    // ---------------------------------------------------------------- livres

    fun openBook(book: Book) {
        if (book.isProtected) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Livre protégé")
                .setMessage("« ${book.title} » est protégé par un DRM : son texte est chiffré et Lecture ne peut pas l'afficher.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        ReaderActivity.open(this, book)
    }

    /** Appui long sur un livre (bibliothèque, accueil). */
    fun bookMenu(book: Book) {
        val actions = buildList {
            if (book.status != Book.DONE) add("Marquer comme lu" to { setStatus(book, Book.DONE) })
            if (book.status != Book.NEW) add("Marquer comme non lu" to { setStatus(book, Book.NEW) })
            add("Informations" to { showInfo(book) })
            add("Retirer de la liste" to { hide(book) })
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(book.title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
    }

    private fun setStatus(book: Book, status: Int) {
        app.scope.launch {
            app.userData.setStatus(book.key, status)
            app.userData.reload()
        }
    }

    private fun hide(book: Book) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.userData.setHidden(book.key, true)
                app.userData.reload()
            }
            Snackbar.make(b.root, "« ${book.title} » retiré de la liste", Snackbar.LENGTH_LONG)
                .setAnchorView(b.bottomNav)
                .setAction("Annuler") {
                    app.scope.launch { app.userData.setHidden(book.key, false); app.userData.reload() }
                }
                .show()
        }
    }

    private fun showInfo(book: Book) {
        val name = book.uri?.let { Uri.parse(it) }?.let { u ->
            Uri.decode(u.lastPathSegment.orEmpty()).substringAfterLast('/').substringAfterLast(':')
        }.orEmpty()
        val msg = buildString {
            if (book.author.isNotEmpty()) append("Auteur : ${book.author}\n")
            append("Fichier : $name\n")
            append(
                when (book.status) {
                    Book.DONE -> "Terminé"
                    Book.READING -> "Lu à ${(book.percent * 100).roundToInt()} %"
                    else -> "Pas encore commencé"
                }
            )
        }
        MaterialAlertDialogBuilder(this).setTitle(book.title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    fun snack(text: String) = Snackbar.make(b.root, text, Snackbar.LENGTH_LONG).setAnchorView(b.bottomNav).show()
}

/** Sélecteur de dossier qui montre la carte SD quand c'est possible. */
class OpenTree : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: android.content.Context, input: Uri?): Intent =
        super.createIntent(context, input)
            .putExtra("android.content.extra.SHOW_ADVANCED", true)
            .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
