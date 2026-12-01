package fr.spotmarine.ui.map

import android.graphics.Bitmap
import fr.spotmarine.data.Grid
import fr.spotmarine.util.ColorScale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

enum class Layer(val label: String, val unit: String, val scale: ColorScale) {
    WIND("Vent", "kts", ColorScale.WIND),
    WAVE("Houle", "m", ColorScale.WAVE),
    TEMP("T° eau/air", "°C", ColorScale.TEMP),
    RAIN("Pluie", "mm/h", ColorScale.PRECIP),
}

/** Image du champ et données associées pour une échéance et un calque. */
class FieldImage(
    val bitmap: Bitmap,
    val values: DoubleArray,
    val dirs: DoubleArray?,
    val latN: Double, val latS: Double, val lonW: Double, val lonE: Double,
)

/**
 * Calcule l'image colorée d'un champ météo : convolution normalisée (champ lisse, bord de côte estompé),
 * lignes réparties en Mercator. Partagé par la carte raster (osmdroid) et la carte vectorielle (MapLibre).
 */
object FieldRenderer {
    fun valuesAt(g: Grid, k: Int, l: Layer): DoubleArray = when (l) {
        Layer.WIND -> g.wind[k]
        Layer.WAVE -> g.wave[k]
        Layer.RAIN -> g.precip[k]
        Layer.TEMP -> DoubleArray(g.sst[k].size) { i -> g.sst[k][i].takeUnless { it.isNaN() } ?: g.temp[k][i] }
    }

    fun render(g: Grid, step: Int, layer: Layer): FieldImage? {
        if (g.time.isEmpty() || g.rows < 2 || g.cols < 2) return null
        val k = step.coerceIn(0, g.time.size - 1)
        val v = valuesAt(g, k, layer)
        val dirs = when (layer) {
            Layer.WIND -> g.windDir[k]
            Layer.WAVE -> g.waveDir[k]
            else -> null
        }
        val rows = g.rows; val cols = g.cols
        // ~512 px de large au plus : assez fin pour un rendu lisse, assez léger pour un vieux téléphone.
        val sub = (512 / (cols - 1)).coerceIn(12, 32)
        val w = (cols - 1) * sub + 1
        val h = (rows - 1) * sub + 1
        val n = w * h
        // Convolution normalisée : on lisse séparément « valeur × poids » et « poids » (0 là où il n'y a
        // pas de donnée, ex. la terre pour la houle). Résultat : champ sans plis et bord de côte estompé.
        val num = FloatArray(n)
        val den = FloatArray(n)
        val lat0 = g.lats.first(); val step = g.lats[1] - g.lats[0]
        val yTop = mercY(g.lats.last()); val yBot = mercY(lat0)
        for (y in 0 until h) {
            // Lignes réparties en Mercator (comme la carte) ; y=0 en haut = latitude max
            val lat = invMercY(yTop + (yBot - yTop) * y / (h - 1).toDouble())
            val fr = ((lat - lat0) / step).coerceIn(0.0, rows - 1.0)
            val r0 = floor(fr).toInt().coerceIn(0, rows - 2)
            val ty = fr - r0
            for (x in 0 until w) {
                val fc = x.toDouble() / sub
                val c0 = floor(fc).toInt().coerceIn(0, cols - 2)
                val tx = fc - c0
                accumulate(
                    v[r0 * cols + c0], v[r0 * cols + c0 + 1],
                    v[(r0 + 1) * cols + c0], v[(r0 + 1) * cols + c0 + 1], tx, ty, num, den, y * w + x,
                )
            }
        }
        val radius = sub / 2
        repeat(2) { // deux passes de flou boîte ≈ flou gaussien
            boxBlur(num, w, h, radius); boxBlur(den, w, h, radius)
        }
        val alpha = if (layer == Layer.RAIN) 190 else 140
        val px = IntArray(n)
        for (k in 0 until n) {
            val d = den[k]
            if (d < 0.2f) continue
            val cover = ((d - 0.2f) / 0.4f).coerceIn(0f, 1f) // fondu sur le bord des données
            val fade = cover * cover * (3 - 2 * cover)
            px[k] = layer.scale.color((num[k] / d).toDouble(), (alpha * fade).toInt())
        }
        return FieldImage(
            Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), v, dirs,
            g.lats.last(), g.lats.first(), g.lons.first(), g.lons.last(),
        )
    }

    /** Ajoute la contribution bilinéaire des 4 coins (les coins sans donnée ne comptent pas). */
    private fun accumulate(
        a: Double, b: Double, c: Double, e: Double, tx: Double, ty: Double,
        num: FloatArray, den: FloatArray, k: Int,
    ) {
        var s = 0.0; var ws = 0.0
        val w0 = (1 - tx) * (1 - ty); val w1 = tx * (1 - ty); val w2 = (1 - tx) * ty; val w3 = tx * ty
        if (!a.isNaN()) { s += a * w0; ws += w0 }
        if (!b.isNaN()) { s += b * w1; ws += w1 }
        if (!c.isNaN()) { s += c * w2; ws += w2 }
        if (!e.isNaN()) { s += e * w3; ws += w3 }
        num[k] = s.toFloat(); den[k] = ws.toFloat()
    }

    /** Flou boîte séparable (fenêtre glissante, bords répliqués), en place. */
    private fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
        if (r < 1) return
        val line = FloatArray(maxOf(w, h))
        val win = 2 * r + 1
        for (y in 0 until h) {
            val o = y * w
            var sum = 0f
            for (i in -r..r) sum += a[o + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                line[x] = sum / win
                sum += a[o + (x + r + 1).coerceAtMost(w - 1)] - a[o + (x - r).coerceAtLeast(0)]
            }
            System.arraycopy(line, 0, a, o, w)
        }
        for (x in 0 until w) {
            var sum = 0f
            for (i in -r..r) sum += a[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                line[y] = sum / win
                sum += a[(y + r + 1).coerceAtMost(h - 1) * w + x] - a[(y - r).coerceAtLeast(0) * w + x]
            }
            for (y in 0 until h) a[y * w + x] = line[y]
        }
    }

    private fun mercY(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))
    private fun invMercY(y: Double) = Math.toDegrees(2 * atan(exp(y)) - PI / 2)

}
