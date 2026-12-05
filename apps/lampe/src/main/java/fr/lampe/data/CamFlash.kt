package fr.lampe.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Flash rapide : la caméra reste ouverte (sans prendre d'image) et le flash bascule d'une image à l'autre.
 * Sur les téléphones où setTorchMode rouvre la caméra à chaque allumage (Android 6 notamment, ~0,5 s),
 * c'est le seul moyen d'aller vite. Demande l'autorisation caméra.
 */
class CamFlash private constructor(
    private val thread: HandlerThread,
    private val device: CameraDevice,
    private val session: CameraCaptureSession,
    private val request: CaptureRequest.Builder,
    private val texture: SurfaceTexture,
    private val surface: Surface,
    /** Images par seconde de la caméra : au plus un changement du flash par image. */
    val fps: Int,
) {
    @Volatile var lost = false
        private set

    /** Allume ou éteint ; faux si la caméra a été perdue (prise par une autre app). */
    fun set(on: Boolean): Boolean {
        if (lost) return false
        request.set(CaptureRequest.FLASH_MODE, if (on) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        return runCatching { session.setRepeatingRequest(request.build(), null, Handler(thread.looper)) }
            .onFailure { lost = true }.isSuccess
    }

    fun close() {
        runCatching { request.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF); session.stopRepeating() }
        runCatching { session.close() }
        runCatching { device.close() }
        surface.release()
        texture.release()
        thread.quitSafely()
    }

    companion object {
        fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        /** Ouvre la caméra du flash ; bloquant (jusqu'à 4 s), à appeler hors du fil principal. Null en cas d'échec. */
        @SuppressLint("MissingPermission") // vérifiée par allowed()
        fun open(ctx: Context): CamFlash? {
            if (!allowed(ctx)) return null
            val id = Torch.id(ctx) ?: return null
            val cm = ctx.getSystemService(CameraManager::class.java) ?: return null
            val chars = runCatching { cm.getCameraCharacteristics(id) }.getOrNull() ?: return null
            val t = HandlerThread("Flash").apply { start() }
            val h = Handler(t.looper)
            var device: CameraDevice? = null
            var session: CameraCaptureSession? = null
            val texture = SurfaceTexture(0)
            val sizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)
            val small = sizes?.minByOrNull { it.width * it.height }
            if (small != null) texture.setDefaultBufferSize(small.width, small.height)
            val surface = Surface(texture)
            var result: CamFlash? = null
            try {
                val opened = CountDownLatch(1)
                cm.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(d: CameraDevice) { device = d; opened.countDown() }
                    override fun onDisconnected(d: CameraDevice) { d.close(); result?.lost = true; opened.countDown() }
                    override fun onError(d: CameraDevice, error: Int) { d.close(); result?.lost = true; opened.countDown() }
                }, h)
                if (!opened.await(4, TimeUnit.SECONDS)) return null
                val d = device ?: return null
                val configured = CountDownLatch(1)
                @Suppress("DEPRECATION") // createCaptureSession(List) : seule forme disponible avant Android 9
                d.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { session = s; configured.countDown() }
                    override fun onConfigureFailed(s: CameraCaptureSession) { configured.countDown() }
                }, h)
                if (!configured.await(4, TimeUnit.SECONDS)) return null
                val s = session ?: return null
                // La plage d'images par seconde la plus rapide : le flash peut changer à chaque image.
                val range = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    ?.maxWithOrNull(compareBy<Range<Int>>({ it.upper }, { it.lower }))
                val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surface)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    if (range != null) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                }
                result = CamFlash(t, d, s, req, texture, surface, range?.upper ?: 30)
                return result
            } catch (_: Exception) {
                return null
            } finally {
                if (result == null) {
                    runCatching { session?.close() }
                    runCatching { device?.close() }
                    surface.release(); texture.release(); t.quitSafely()
                }
            }
        }
    }
}
