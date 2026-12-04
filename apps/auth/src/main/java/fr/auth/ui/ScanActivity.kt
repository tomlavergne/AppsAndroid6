@file:Suppress("DEPRECATION") // android.hardware.Camera : marche dès Android 6 sans bibliothèque en plus.

package fr.auth.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Camera
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.SurfaceHolder
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import fr.auth.databinding.ActivityScanBinding
import kotlin.concurrent.thread
import kotlin.math.abs

/** Lit un QR code à la caméra (ou dans une image) et renvoie son texte ([EXTRA_TEXT]). */
class ScanActivity : AppCompatActivity(), SurfaceHolder.Callback {
    private lateinit var b: ActivityScanBinding
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var camera: Camera? = null
    private var surfaceReady = false
    private var asked = false
    private var done = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else denied()
    }
    private val image = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Screen.prepare(this)
        super.onCreate(savedInstanceState)
        b = ActivityScanBinding.inflate(layoutInflater)
        setContentView(b.root)
        Screen.insets(b.root)
        b.close.setOnClickListener { finish() }
        b.fromImage.setOnClickListener { image.launch("image/*") }
        b.preview.holder.addCallback(this)
        asked = savedInstanceState?.getBoolean(STATE_ASKED) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ASKED, asked)
    }

    override fun onResume() {
        super.onResume()
        when {
            granted() -> start()
            !asked -> { asked = true; permission.launch(Manifest.permission.CAMERA) }
            else -> denied()
        }
    }

    override fun onPause() {
        super.onPause()
        stop()
    }

    private fun granted() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun denied() {
        b.hint.text = "Sans accès à la caméra, choisis plutôt une capture d'écran du QR code."
        b.hint.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        stop()
    }

    // ------------------------------------------------------------------ caméra

    private fun backCamera(): Int {
        val info = Camera.CameraInfo()
        for (i in 0 until Camera.getNumberOfCameras()) {
            Camera.getCameraInfo(i, info)
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) return i
        }
        return if (Camera.getNumberOfCameras() > 0) 0 else -1
    }

    private fun start() {
        if (camera != null || !surfaceReady || done || !granted() || isFinishing) return
        val id = backCamera()
        if (id < 0) { noCamera(); return }
        val cam = try { Camera.open(id) } catch (e: RuntimeException) { null } ?: run { noCamera(); return }
        camera = cam
        try {
            val info = Camera.CameraInfo().also { Camera.getCameraInfo(id, it) }
            val degrees = when (windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
            }
            val orientation = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) (360 - (info.orientation + degrees) % 360) % 360
            else (info.orientation - degrees + 360) % 360
            cam.setDisplayOrientation(orientation)

            val p = cam.parameters
            val size = p.supportedPreviewSizes.minByOrNull { abs(it.width * it.height - 1280 * 720) } ?: p.previewSize
            p.setPreviewSize(size.width, size.height)
            val modes = p.supportedFocusModes.orEmpty()
            val continuous = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in modes
            when {
                continuous -> p.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                Camera.Parameters.FOCUS_MODE_AUTO in modes -> p.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
            }
            if (p.supportedSceneModes.orEmpty().contains(Camera.Parameters.SCENE_MODE_BARCODE)) p.sceneMode = Camera.Parameters.SCENE_MODE_BARCODE
            cam.parameters = p
            fit(size.width, size.height, orientation % 180 != 0)

            val w = HandlerThread("qr").also { it.start() }
            worker = w
            val decoder = Handler(w.looper)
            val (pw, ph) = size.width to size.height
            val bufSize = pw * ph * 3 / 2
            repeat(2) { cam.addCallbackBuffer(ByteArray(bufSize)) }
            cam.setPreviewCallbackWithBuffer { data, c ->
                decoder.post {
                    val text = runCatching { Qr.fromFrame(data, pw, ph) }.getOrNull()
                    main.post {
                        if (text != null) found(text)
                        if (camera === c) c.addCallbackBuffer(data)
                    }
                }
            }
            cam.setPreviewDisplay(b.preview.holder)
            cam.startPreview()
            if (!continuous && Camera.Parameters.FOCUS_MODE_AUTO in modes) main.post(refocus)
        } catch (e: Exception) {
            stop()
            noCamera()
        }
    }

    /** Mise au point répétée pour les caméras sans mise au point continue. */
    private val refocus = object : Runnable {
        override fun run() {
            val c = camera ?: return
            runCatching { c.cancelAutoFocus(); c.autoFocus { _, _ -> } }
            main.postDelayed(this, 2000)
        }
    }

    /** L'aperçu remplit l'écran sans être déformé (le surplus est rogné). */
    private fun fit(pw: Int, ph: Int, rotated: Boolean) {
        val vw = b.root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val vh = b.root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val (cw, ch) = if (rotated) ph to pw else pw to ph
        val scale = maxOf(vw.toFloat() / cw, vh.toFloat() / ch)
        b.preview.layoutParams = FrameLayout.LayoutParams((cw * scale).toInt(), (ch * scale).toInt(), android.view.Gravity.CENTER)
    }

    private fun stop() {
        main.removeCallbacks(refocus)
        camera?.let { c ->
            camera = null
            runCatching { c.setPreviewCallbackWithBuffer(null); c.stopPreview(); c.release() }
        }
        worker?.quitSafely()
        worker = null
    }

    private fun noCamera() {
        b.hint.text = "La caméra est indisponible. Choisis plutôt une capture d'écran du QR code."
    }

    // ------------------------------------------------------------------ résultat

    private fun found(text: String) {
        if (done) return
        if (!text.trim().startsWith("otpauth", ignoreCase = true)) {
            b.hint.text = "Ce QR code n'est pas un code de double authentification."
            return
        }
        done = true
        stop()
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    private fun readImage(uri: Uri) {
        thread {
            val text = runCatching { Qr.fromImage(contentResolver, uri) }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (text == null) b.hint.text = "Aucun QR code trouvé dans cette image." else found(text)
            }
        }
    }

    companion object {
        const val EXTRA_TEXT = "text"
        private const val STATE_ASKED = "asked"
    }
}
