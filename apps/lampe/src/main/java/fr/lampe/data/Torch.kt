package fr.lampe.data

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build

/** Le flash de l'appareil photo, sans ouvrir la caméra (CameraManager.setTorchMode). */
object Torch {
    private var cachedId: String? = null
    private var looked = false
    private var cachedLevels = 0

    private fun cm(ctx: Context) = ctx.getSystemService(CameraManager::class.java)

    /** Caméra qui a un flash (celle du dos de préférence) ; null si le téléphone n'en a pas. */
    fun id(ctx: Context): String? {
        if (looked) return cachedId
        val cm = cm(ctx) ?: return null
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val withFlash = ids.filter { runCatching { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }.getOrDefault(false) }
        cachedId = withFlash.firstOrNull {
            runCatching { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }.getOrDefault(false)
        } ?: withFlash.firstOrNull()
        looked = true
        return cachedId
    }

    /** Nombre de niveaux d'intensité (1 : pas de réglage possible). */
    fun levels(ctx: Context): Int {
        if (cachedLevels > 0) return cachedLevels
        if (Build.VERSION.SDK_INT < 33) return 1.also { cachedLevels = it }
        val id = id(ctx) ?: return 1
        cachedLevels = runCatching { cm(ctx)!!.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) }.getOrNull() ?: 1
        return cachedLevels
    }

    /** Allume ou éteint ; [level] de 1 à [levels] (0 = le plus fort). Faux si le flash est indisponible (caméra utilisée…). */
    @Synchronized
    fun set(ctx: Context, on: Boolean, level: Int = 0): Boolean {
        val id = id(ctx) ?: return false
        val cm = cm(ctx) ?: return false
        return runCatching {
            val max = levels(ctx)
            if (on && Build.VERSION.SDK_INT >= 33 && max > 1) {
                cm.turnOnTorchWithStrengthLevel(id, if (level in 1..max) level else max)
            } else {
                cm.setTorchMode(id, on)
            }
        }.isSuccess
    }
}
