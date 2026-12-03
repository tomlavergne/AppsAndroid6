package fr.galerie.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.galerie.App
import fr.galerie.data.Album
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.data.MediaRepo
import fr.galerie.databinding.ActivityPickBinding
import kotlinx.coroutines.launch

/**
 * « Choisir une photo » pour une autre app (pièce jointe, photo de contact…) :
 * GET_CONTENT et PICK, une ou plusieurs photos ou vidéos selon la demande.
 */
class PickActivity : BaseActivity() {
    private lateinit var b: ActivityPickBinding
    private lateinit var adapter: GridAdapter
    private var all: List<Media> = emptyList()
    private var items: List<Media> = emptyList()
    private var albums: List<Album> = emptyList()
    private var album: Album? = null
    private var asked = false

    private var images = true
    private var videos = true
    private var multiple = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { check() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPickBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(b.root)
        readRequest()
        b.title.text = when {
            !videos -> if (multiple) "Choisir des photos" else "Choisir une photo"
            !images -> if (multiple) "Choisir des vidéos" else "Choisir une vidéo"
            else -> if (multiple) "Choisir des fichiers" else "Choisir un fichier"
        }
        b.close.setOnClickListener { setResult(RESULT_CANCELED); finish() }
        b.album.setOnClickListener { chooseAlbum() }
        b.done.visibility = if (multiple) View.VISIBLE else View.GONE
        b.done.setOnClickListener { finishWith(items.filter { it.key in adapter.selected }) }
        b.allow.setOnClickListener {
            if (asked && App.permissions.none { shouldShowRequestPermissionRationale(it) }) {
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            } else {
                asked = true
                permissions.launch(App.permissions)
            }
        }

        adapter = GridAdapter(
            onOpen = { finishWith(listOf(items[it.index])) },
            onSelection = { keys ->
                b.done.isEnabled = keys.isNotEmpty()
                b.done.text = if (keys.isEmpty()) "Valider" else "Valider (${keys.size})"
            },
        )
        adapter.alwaysSelecting = multiple
        val columns = app.prefs.columns
        b.grid.layoutManager = GridLayoutManager(this, columns).apply { spanSizeLookup = adapter.spans(columns) }
        adapter.setColumns(b.grid, columns)
        b.grid.adapter = adapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.library.collect { list ->
                    all = list.orEmpty().filter { (it.video && videos) || (!it.video && images) }
                    albums = Grouping.albums(all)
                    album = album?.let { a -> albums.firstOrNull { it.id == a.id } }
                    show(list != null)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        check()
    }

    /** Ce que l'app demande : type (image, vidéo ou les deux) et nombre. */
    private fun readRequest() {
        val types = buildList {
            intent.type?.let { add(it) }
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.let { addAll(it) }
            intent.data?.toString()?.let { u ->
                if ("/video" in u) add("video/*")
                if ("/images" in u) add("image/*")
            }
        }.map { it.lowercase() }
        // « vnd.android.cursor.dir/image » : forme ancienne de PICK.
        fun wants(kind: String) = types.isEmpty() || types.any { it == "*/*" || it.startsWith("$kind/") || it.endsWith("/$kind") }
        images = wants("image")
        videos = wants("video")
        if (!images && !videos) images = true
        multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
    }

    private fun check() {
        val ok = App.canRead(this)
        if (ok) {
            if (app.library.value == null) app.reload()
        } else if (!asked) {
            asked = true
            permissions.launch(App.permissions)
        }
        show(app.library.value != null)
    }

    private fun show(loaded: Boolean) {
        items = album?.let { a -> all.filter { it.bucketId == a.id } } ?: all
        adapter.submit(GridRow.of(Grouping.byDay(items, System.currentTimeMillis())))
        b.album.text = (album?.name ?: if (videos && !images) "Toutes les vidéos" else "Toutes les photos") + "  ▾"
        val allowed = App.canRead(this)
        b.empty.visibility = if (!allowed || (loaded && items.isEmpty())) View.VISIBLE else View.GONE
        b.allow.visibility = if (allowed) View.GONE else View.VISIBLE
        b.emptyText.text = if (allowed) "Rien à choisir" else "Galerie n'a pas accès à tes photos"
    }

    private fun chooseAlbum() {
        val names = listOf(if (videos && !images) "Toutes les vidéos" else "Toutes les photos") + albums.map { "${it.name} (${it.count})" }
        val current = album?.let { a -> albums.indexOfFirst { it.id == a.id } + 1 } ?: 0
        MaterialAlertDialogBuilder(this).setTitle("Album")
            .setSingleChoiceItems(names.toTypedArray(), current) { d, i ->
                d.dismiss()
                album = if (i == 0) null else albums[i - 1]
                adapter.clearSelection()
                show(true)
                b.grid.scrollToPosition(0)
            }.show()
    }

    private fun finishWith(chosen: List<Media>) {
        if (chosen.isEmpty()) return
        val uris = chosen.map { MediaRepo.uri(it) }
        // setType efface l'adresse : les deux ensemble.
        val data = Intent().setDataAndType(uris[0], Actions.commonMime(chosen.map { it.mime })).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        data.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        setResult(RESULT_OK, data)
        finish()
    }
}
