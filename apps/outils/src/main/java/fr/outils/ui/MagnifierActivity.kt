package fr.outils.ui

import android.Manifest
import android.os.Bundle
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import fr.outils.R
import fr.outils.cam.CameraPreview

/** Loupe : caméra arrière zoomée, lampe, image figée pour lire tranquillement. */
class MagnifierActivity : ToolActivity() {
    private var cam: CameraPreview? = null
    private var asked = false
    private lateinit var torch: MaterialButton
    private lateinit var freeze: MaterialButton
    private lateinit var zoom: Slider

    private val perm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) setup() else denied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Loupe"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (granted(Manifest.permission.CAMERA)) setup()
        else if (savedInstanceState == null) { asked = true; perm.launch(Manifest.permission.CAMERA) } else denied()
    }

    private fun denied() {
        message("La loupe a besoin de la caméra.", "Autoriser") {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) || !asked) { asked = true; perm.launch(Manifest.permission.CAMERA) }
            else openAppSettings()
        }
    }

    private fun setup() {
        val tv = TextureView(this)
        content(tv)
        val c = CameraPreview(this, tv)
        cam = c
        c.onError = { message(it) }
        b.footer.removeAllViews()
        zoom = Slider(this).apply {
            valueFrom = 1f
            valueTo = maxOf(1.01f, c.maxZoom)
            value = minOf(valueTo, 2f)
            contentDescription = "Zoom"
            addOnChangeListener { _, v, _ -> c.zoom = v }
        }
        b.footer.addView(zoom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        torch = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            text = "Lampe"; setIconResource(R.drawable.ic_flash)
            visibility = if (c.hasFlash) View.VISIBLE else View.GONE
            setOnClickListener { c.torch = !c.torch; isChecked = c.torch; text = if (c.torch) "Éteindre" else "Lampe" }
        }
        freeze = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            text = "Figer"; setIconResource(R.drawable.ic_pause)
            setOnClickListener {
                c.frozen = !c.frozen
                text = if (c.frozen) "Reprendre" else "Figer"
                setIconResource(if (c.frozen) R.drawable.ic_play else R.drawable.ic_pause)
            }
        }
        val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (4 * dp).toInt(); marginEnd = (4 * dp).toInt() } }
        row.addView(torch, lp())
        row.addView(freeze, lp())
        b.footer.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        c.zoom = zoom.value
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) c.start()
    }

    override fun onResume() {
        super.onResume()
        cam?.let {
            it.start()
            it.zoom = zoom.value
            freeze.text = "Figer"; freeze.setIconResource(R.drawable.ic_pause)
            torch.text = "Lampe"; it.torch = false
        }
    }

    override fun onPause() {
        cam?.let { it.frozen = false; it.stop() }
        super.onPause()
    }
}
