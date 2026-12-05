package fr.photo.cam

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Lit les QR codes dans les images de la caméra (luminance seule), avec ZXing comme Authentificateur.
 * Une image sur deux essaie aussi les couleurs inversées (QR clair sur fond sombre).
 */
class QrScan(private val found: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.TRY_HARDER to true,
    )
    private var buffer = ByteArray(0)
    private var frame = 0

    @Volatile var paused = false

    override fun analyze(image: ImageProxy) {
        try {
            if (paused) return
            val plane = image.planes[0]
            val stride = plane.rowStride
            val h = image.height
            val buf = plane.buffer.apply { rewind() }
            val size = minOf(buf.remaining(), stride * h)
            if (buffer.size < stride * h) buffer = ByteArray(stride * h)
            buf.get(buffer, 0, size)
            // Le carré central : là où l'on vise, et plus rapide à lire.
            val side = minOf(image.width, h) * 9 / 10
            val left = (image.width - side) / 2
            val top = (h - side) / 2
            val src: LuminanceSource = PlanarYUVLuminanceSource(buffer, stride, h, left, top, side, side, false)
            frame++
            val text = decode(src) ?: if (frame % 2 == 0) decode(src.invert()) else null
            if (text != null && !paused) {
                paused = true
                found(text)
            }
        } finally {
            image.close()
        }
    }

    private fun decode(src: LuminanceSource): String? {
        for (bin in listOf(HybridBinarizer(src), GlobalHistogramBinarizer(src))) {
            try {
                return reader.decode(BinaryBitmap(bin), hints).text
            } catch (_: Exception) {
                reader.reset()
            }
        }
        return null
    }
}
