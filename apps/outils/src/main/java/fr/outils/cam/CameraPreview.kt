package fr.outils.cam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import fr.outils.data.Zoom
import kotlin.math.abs

/**
 * Image de la caméra arrière dans un TextureView (Camera2), recadrée pour remplir la vue, en portrait.
 * Zoom numérique, lampe et image figée. Toutes les commandes s'appellent depuis le fil principal.
 */
class CameraPreview(private val ctx: Context, private val view: TextureView) {
    private val cm = ctx.getSystemService(CameraManager::class.java)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var request: CaptureRequest.Builder? = null
    private var cameraId: String? = null
    private var active: Rect? = null
    private var wanted = false

    var maxZoom = 1f
        private set
    var hasFlash = false
        private set
    var zoom = 1f
        set(v) { field = v.coerceIn(1f, maxZoom); applySettings() }
    var torch = false
        set(v) { field = v; applySettings() }
    var frozen = false
        set(v) {
            field = v
            val s = session ?: return
            runCatching { if (v) s.stopRepeating() else request?.let { s.setRepeatingRequest(it.build(), null, handler) } }
        }

    /** Appelé si la caméra ne peut pas s'ouvrir (occupée, refusée…). */
    var onError: ((String) -> Unit)? = null

    init {
        cameraId = runCatching {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
                ?: cm.cameraIdList.firstOrNull()
        }.getOrNull()
        cameraId?.let { id ->
            val c = cm.getCameraCharacteristics(id)
            maxZoom = (c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f).coerceAtLeast(1f)
            hasFlash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        }
    }

    val available get() = cameraId != null

    /** Ouvre la caméra dès que la vue est prête ; à appeler dans onResume, avec la permission accordée. */
    fun start() {
        wanted = true
        if (cameraId == null) { onError?.invoke("Pas de caméra sur ce téléphone"); return }
        if (view.isAvailable) open()
        else view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { if (wanted) open() }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fit() }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    fun stop() {
        wanted = false
        runCatching { session?.close() }
        runCatching { device?.close() }
        session = null; device = null; request = null
        thread?.quitSafely()
        thread = null; handler = null
    }

    private var size: Size? = null

    @SuppressLint("MissingPermission") // vérifiée par l'écran avant start()
    private fun open() {
        if (device != null) return
        val id = cameraId ?: return
        val t = HandlerThread("Camera").apply { start() }
        thread = t
        handler = Handler(t.looper)
        val map = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        size = choose(map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty().toTypedArray())
        fit()
        try {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    if (!wanted) { d.close(); return }
                    device = d
                    session(d)
                }
                override fun onDisconnected(d: CameraDevice) { d.close(); device = null }
                override fun onError(d: CameraDevice, error: Int) {
                    d.close(); device = null
                    view.post { onError?.invoke("Caméra indisponible (utilisée par une autre app ?)") }
                }
            }, handler)
        } catch (e: Exception) {
            onError?.invoke("Caméra indisponible")
        }
    }

    @Suppress("DEPRECATION") // createCaptureSession(List) : la seule forme avant Android 9
    private fun session(d: CameraDevice) {
        val st = view.surfaceTexture ?: return
        size?.let { st.setDefaultBufferSize(it.width, it.height) }
        val surface = Surface(st)
        val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        request = req
        d.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (device == null) { s.close(); return }
                session = s
                view.post { applySettings() }
            }
            override fun onConfigureFailed(s: CameraCaptureSession) {
                view.post { onError?.invoke("Caméra indisponible") }
            }
        }, handler)
    }

    /** Zoom et lampe appliqués à l'image en cours. */
    private fun applySettings() {
        val req = request ?: return
        val s = session ?: return
        active?.let { a ->
            val c = Zoom.crop(a.width(), a.height(), zoom)
            req.set(CaptureRequest.SCALER_CROP_REGION, Rect(a.left + c.left, a.top + c.top, a.left + c.left + c.width, a.top + c.top + c.height))
        }
        req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        req.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        if (!frozen) runCatching { s.setRepeatingRequest(req.build(), null, handler) }
    }

    /** Taille d'image proche de l'écran (en paysage pour le capteur), 1920 × 1080 au plus. */
    private fun choose(sizes: Array<Size>): Size? {
        if (sizes.isEmpty()) return null
        val vw = maxOf(view.width, view.height).coerceAtLeast(1)
        val vh = minOf(view.width, view.height).coerceAtLeast(1)
        val ratio = vw.toFloat() / vh
        val ok = sizes.filter { it.width <= 1920 && it.height <= 1080 }.ifEmpty { sizes.toList() }
        return ok.minWith(compareBy<Size> { abs(it.width.toFloat() / it.height - ratio) }.thenBy { abs(it.width - vw) })
    }

    /** Recadre l'image pour remplir la vue sans la déformer (écran en portrait, capteur en paysage). */
    private fun fit() {
        val s = size ?: return
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w <= 0 || h <= 0) return
        // En portrait, l'image arrive tournée : sa largeur à l'écran est la hauteur du capteur.
        val iw = s.height.toFloat()
        val ih = s.width.toFloat()
        val scale = maxOf(w / iw, h / ih)
        val m = Matrix()
        m.setScale(iw * scale / w, ih * scale / h, w / 2, h / 2)
        view.post { view.setTransform(m) }
    }
}
