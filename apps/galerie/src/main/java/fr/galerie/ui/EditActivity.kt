package fr.galerie.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.galerie.App
import fr.galerie.data.Bitmaps
import fr.galerie.data.EditSource
import fr.galerie.data.Editor
import fr.galerie.databinding.ActivityEditBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Rotation et recadrage ; le résultat est une copie, l'original reste tel quel. */
class EditActivity : BaseActivity() {
    private lateinit var b: ActivityEditBinding
    private lateinit var src: EditSource
    private var saving = false

    private val formats = listOf<Pair<String, Float?>>("Libre" to null, "Carré" to 1f, "4:3" to 4f / 3, "3:4" to 3f / 4, "16:9" to 16f / 9, "9:16" to 9f / 16)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityEditBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(b.root)
        src = EditSource(
            intent.data ?: return finish(),
            intent.getStringExtra(EXTRA_NAME) ?: "image.jpg",
            intent.getLongExtra(EXTRA_DATE, 0),
            intent.getStringExtra(EXTRA_PATH),
            intent.getStringExtra(EXTRA_REL),
        )
        b.close.setOnClickListener { leave() }
        b.rotateLeft.setOnClickListener { b.crop.rotate(-90); updated() }
        b.rotateRight.setOnClickListener { b.crop.rotate(90); updated() }
        b.reset.setOnClickListener { b.crop.reset(); b.format.text = formats[0].first; updated() }
        b.format.setOnClickListener { chooseFormat() }
        b.save.setOnClickListener { save() }
        b.crop.onChange = { updated() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        load()
    }

    private fun load() {
        val ctx = applicationContext
        // Assez grand pour garder la qualité d'une photo d'appareil, sans dépasser la mémoire de l'app.
        val max = if (Runtime.getRuntime().maxMemory() >= 256L * 1024 * 1024) 4096 else 2560
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { Bitmaps.decode(ctx, src.uri, max) }
            b.progress.visibility = View.GONE
            if (bmp == null) {
                Toast.makeText(ctx, "Image illisible", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            b.crop.bitmap = bmp
            updated()
        }
    }

    private fun updated() {
        b.save.isEnabled = !saving && b.crop.bitmap != null && b.crop.changed
    }

    private fun chooseFormat() {
        val current = formats.indexOfFirst { it.second == b.crop.ratio }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this).setTitle("Format du cadre")
            .setSingleChoiceItems(formats.map { it.first }.toTypedArray(), current) { d, i ->
                d.dismiss()
                b.crop.ratio = formats[i].second
                b.format.text = formats[i].first
                updated()
            }.show()
    }

    private fun leave() {
        if (!b.crop.changed || saving) return finish()
        MaterialAlertDialogBuilder(this).setMessage("Abandonner les modifications ?")
            .setNegativeButton("Continuer", null)
            .setPositiveButton("Abandonner") { _, _ -> finish() }
            .show()
    }

    private fun save() {
        val bmp = b.crop.bitmap ?: return
        val rotation = b.crop.rotation90
        val c = b.crop.crop
        val frac = floatArrayOf(c.left, c.top, c.right, c.bottom)
        saving = true
        updated()
        b.progress.visibility = View.VISIBLE
        val ctx = applicationContext
        App.instance.scope.launch {
            val name = runCatching {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val turned = if (rotation == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                val r = Editor.cropRect(turned.width, turned.height, frac[0], frac[1], frac[2], frac[3])
                val out = Bitmap.createBitmap(turned, r[0], r[1], r[2] - r[0], r[3] - r[1])
                Editor.save(ctx, out, src)
            }.getOrNull()
            withContext(Dispatchers.Main) {
                Toast.makeText(ctx, if (name != null) "Copie enregistrée : $name" else "Échec de l'enregistrement", Toast.LENGTH_LONG).show()
                if (name != null) {
                    App.instance.reload()
                    finish()
                } else if (!isFinishing) {
                    saving = false
                    b.progress.visibility = View.GONE
                    updated()
                }
            }
        }
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_DATE = "date"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_REL = "rel"

        fun intent(ctx: Context, s: EditSource): Intent = Intent(ctx, EditActivity::class.java)
            .setData(s.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(EXTRA_NAME, s.name).putExtra(EXTRA_DATE, s.date)
            .putExtra(EXTRA_PATH, s.path).putExtra(EXTRA_REL, s.relPath)
    }
}
