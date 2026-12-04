package fr.auth.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Lecture et dessin des QR codes avec ZXing (hors ligne, sans Google). */
object Qr {
    private val fast = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.CHARACTER_SET to "UTF-8")
    private val hard = fast + (DecodeHintType.TRY_HARDER to true)

    private fun decode(src: LuminanceSource, hints: Map<DecodeHintType, Any>): String? {
        val reader = QRCodeReader()
        for (bin in listOf(HybridBinarizer(src), GlobalHistogramBinarizer(src))) {
            try {
                return reader.decode(BinaryBitmap(bin), hints).text
            } catch (_: Exception) {
                reader.reset()
            }
        }
        return null
    }

    /** Image de la caméra (NV21) : on ne lit que la luminance. */
    fun fromFrame(data: ByteArray, width: Int, height: Int): String? =
        decode(PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false), fast)

    /** QR code dans une image (capture d'écran…), réduite à 2000 px au plus. */
    fun fromImage(cr: ContentResolver, uri: Uri): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val src = RGBLuminanceSource(bmp.width, bmp.height, px)
        bmp.recycle()
        // Thème sombre : QR code clair sur fond foncé, d'où l'essai en négatif.
        return decode(src, hard) ?: decode(src.invert(), hard)
    }

    /** QR code noir sur blanc, [size] pixels de côté. */
    fun draw(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8"),
        )
        val n = m.width
        val scale = maxOf(1, size / n)
        val px = IntArray(n * n) { i -> if (m[i % n, i / n]) Color.BLACK else Color.WHITE }
        val small = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        val big = Bitmap.createScaledBitmap(small, n * scale, n * scale, false)
        if (big !== small) small.recycle()
        return big
    }
}
