package fr.musique.ui.editor

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.databinding.SheetTagEditorBinding
import fr.musique.tags.FileName
import fr.musique.tags.NeedsAccessException
import fr.musique.tags.PathMap
import fr.musique.tags.TagEdit
import fr.musique.tags.TagInfo
import fr.musique.ui.nowplaying.ExpandedSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Édition des tags d'un titre ou d'un album entier. En mode album, un champ dont les valeurs diffèrent
 * reste vide (« valeurs multiples ») et n'est modifié que si on y tape quelque chose.
 */
class TagEditorSheet : ExpandedSheet() {
    private var _b: SheetTagEditorBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val paths get() = requireArguments().getStringArrayList("paths")!!
    private val multi get() = paths.size > 1

    /** Valeur initiale affichée de chaque champ (null = valeurs multiples). */
    private val initial = HashMap<EditText, String?>()
    private var newCover: ByteArray? = null
    private var removeCover = false
    private var hadCover = false
    private var saving = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        viewLifecycleOwner.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) { vm.app.tagEditor.coverFrom(uri) }
            if (bytes == null) {
                (activity as? MainActivity)?.snack("Image illisible")
                return@launch
            }
            newCover = bytes
            removeCover = false
            showCover(bytes)
            b.coverState.text = "Nouvelle pochette"
        }
    }

    private val pickTree = registerForActivityResult(OpenTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { vm.app.tagEditor.persist(uri) }
        save()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = SheetTagEditorBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onStart() {
        super.onStart()
        // Pas de clavier à l'ouverture : il masquerait la moitié d'un petit écran.
        dialog?.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.heading.text = if (multi) "Modifier ${paths.size} titres" else "Modifier les infos"
        b.files.text = if (multi) "${paths.size} fichiers · ${paths.first().substringBeforeLast('/')}" else paths.first()
        b.trackLayout.visibility = if (multi) View.GONE else View.VISIBLE
        b.titleFieldLayout.visibility = if (multi) View.GONE else View.VISIBLE
        b.fromName.visibility = if (multi) View.GONE else View.VISIBLE
        b.fromNames.visibility = if (multi) View.VISIBLE else View.GONE
        b.fromName.setOnClickListener {
            val f = FileName.parse(paths.first())
            b.titleField.setText(f.title)
            f.artist?.let { b.artist.setText(it) }
            f.track?.let { b.track.setText(it) }
        }
        b.fromNames.setOnCheckedChangeListener { _, on ->
            b.artistLayout.isEnabled = !on
            b.artistLayout.helperText = if (on) "Pris dans le nom de chaque fichier" else null
            b.fromNamesPreview.visibility = if (on) View.VISIBLE else View.GONE
            if (on) {
                val ex = FileName.parse(paths.first())
                b.fromNamesPreview.text = "« Artiste - Titre.mp3 ». Ex. : titre « ${ex.title} »" +
                    (ex.artist?.let { ", artiste « $it »" } ?: "")
            }
        }
        b.pickCover.setOnClickListener { pickImage.launch("image/*") }
        b.removeCover.setOnClickListener {
            newCover = null
            removeCover = true
            b.cover.setImageResource(R.drawable.art_placeholder)
            b.coverState.text = "Pochette retirée"
        }
        b.cancel.setOnClickListener { dismiss() }
        b.save.setOnClickListener { save() }
        setEnabled(false)

        viewLifecycleOwner.lifecycleScope.launch {
            val infos = withContext(Dispatchers.IO) { paths.map { vm.app.tagEditor.readInfo(it) } }
            fill(infos)
            setEnabled(true)
        }
    }

    private fun fill(infos: List<TagInfo>) {
        fun common(get: (TagInfo) -> String): String? = infos.map(get).distinct().singleOrNull()
        fun bind(field: EditText, layout: TextInputLayout, value: String?) {
            initial[field] = value
            field.setText(value.orEmpty())
            if (value == null) layout.placeholderText = "Valeurs multiples (inchangé)"
        }
        // Repli sur MediaStore quand le fichier n'a pas de tag (titre déduit du nom de fichier, etc.)
        val track = if (!multi) vm.track(paths.first()) else null
        bind(b.titleField, b.titleFieldLayout, common { it.title }?.ifEmpty { track?.title.orEmpty() })
        bind(b.artist, b.artistLayout, common { it.artist })
        bind(b.album, b.albumLayout, common { it.album })
        bind(b.albumArtist, b.albumArtistLayout, common { it.albumArtist })
        bind(b.track, b.trackLayout, common { it.track })
        bind(b.year, b.yearLayout, common { it.year })
        bind(b.genre, b.genreLayout, common { it.genre })

        val covers = infos.map { it.cover }
        hadCover = covers.any { it != null }
        val first = covers.firstOrNull { it != null }
        if (first != null) showCover(first) else b.cover.setImageResource(R.drawable.art_placeholder)
        b.coverState.text = when {
            first == null -> "Aucune pochette"
            multi && covers.any { it == null } -> "Sur une partie des titres"
            multi && covers.map { it!!.contentHashCode() }.distinct().size > 1 -> "Différentes selon les titres"
            else -> ""
        }
        b.removeCover.visibility = if (hadCover) View.VISIBLE else View.GONE
    }

    private fun showCover(bytes: ByteArray) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= 300) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.let { b.cover.setImageBitmap(it) }
    }

    /** Valeur à écrire : null si le champ n'a pas été modifié. */
    private fun changed(field: EditText): String? {
        val now = field.text.toString().trim()
        val before = initial[field]
        return when {
            before == null -> now.ifEmpty { null } // valeurs multiples : seulement si on a saisi quelque chose
            now == before -> null
            else -> now
        }
    }

    /** Modification d'un fichier : commune, plus titre/artiste tirés de son nom si demandé. */
    private fun editFor(base: TagEdit, path: String, fromNames: Boolean): TagEdit {
        if (!fromNames) return base
        val f = FileName.parse(path)
        return base.copy(title = f.title, artist = f.artist ?: base.artist, track = f.track ?: base.track)
    }

    private fun buildEdit() = TagEdit(
        title = if (multi) null else changed(b.titleField),
        artist = changed(b.artist),
        album = changed(b.album),
        albumArtist = changed(b.albumArtist),
        track = if (multi) null else changed(b.track),
        year = changed(b.year),
        genre = changed(b.genre),
        cover = newCover,
        removeCover = removeCover && newCover == null,
    )

    private fun save() {
        if (saving || _b == null) return
        val edit = buildEdit()
        val fromNames = multi && b.fromNames.isChecked
        if (edit.isEmpty && !fromNames) { dismiss(); return }
        saving = true
        isCancelable = false // une série d'écritures ne doit pas être interrompue en fermant la feuille
        setEnabled(false)
        b.progress.visibility = View.VISIBLE
        b.progress.isIndeterminate = true
        viewLifecycleOwner.lifecycleScope.launch {
            val blocked = withContext(Dispatchers.IO) { vm.app.tagEditor.firstInaccessible(paths) }
            if (blocked != null) {
                saving = false
                setEnabled(true)
                b.progress.visibility = View.INVISIBLE
                askAccess(blocked)
                return@launch
            }
            try {
                vm.writeTags(paths, { p -> editFor(edit, p, fromNames) }) { done, total ->
                    b.root.post {
                        if (_b == null) return@post
                        b.progress.isIndeterminate = false
                        b.progress.max = total
                        b.progress.progress = done
                    }
                }
                (activity as? MainActivity)?.snack(
                    if (multi) "${paths.size} fichiers mis à jour" else "Infos enregistrées dans le fichier"
                )
                dismiss()
            } catch (e: NeedsAccessException) {
                askAccess(e.path)
            } catch (e: Exception) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Échec de l'enregistrement")
                    .setMessage(e.message ?: e.javaClass.simpleName)
                    .setPositiveButton("OK", null)
                    .show()
            } finally {
                saving = false
                isCancelable = true
                if (_b != null) {
                    setEnabled(true)
                    b.progress.visibility = View.INVISIBLE
                }
            }
        }
    }

    /** Explique puis ouvre le sélecteur de dossier du système, positionné si possible sur la carte SD. */
    private fun askAccess(path: String) {
        val vol = PathMap.split(path)?.first
        val where = if (vol == null || vol == "primary") "le dossier de ta musique" else "la racine de la carte SD"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Autoriser la modification")
            .setMessage(
                "Android demande ton accord une seule fois pour modifier les fichiers de ce stockage.\n\n" +
                    "Dans l'écran suivant, choisis $where puis touche « Sélectionner » (ou « Utiliser ce dossier »).\n\n" +
                    "Si la carte SD n'apparaît pas, ouvre le menu ⋮ et active « Afficher la carte SD »."
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                val hint = vol?.let { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "$it:") }
                runCatching { pickTree.launch(hint) }
            }
            .show()
    }

    private fun setEnabled(on: Boolean) {
        listOf(b.titleField, b.artist, b.album, b.albumArtist, b.track, b.year, b.genre).forEach { it.isEnabled = on }
        b.save.isEnabled = on
        b.fromName.isEnabled = on
        b.fromNames.isEnabled = on
        b.pickCover.isEnabled = on
        b.removeCover.isEnabled = on
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        fun newInstance(paths: List<String>) = TagEditorSheet().apply {
            arguments = bundleOf("paths" to ArrayList(paths))
        }

    }
}

/** Sélecteur de dossier qui montre aussi les stockages (extra reconnu par le sélecteur du système). */
class OpenTree : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: android.content.Context, input: android.net.Uri?): Intent =
        super.createIntent(context, input)
            .putExtra("android.content.extra.SHOW_ADVANCED", true)
            .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
}
