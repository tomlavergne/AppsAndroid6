package fr.spotmarine.ui.map

import fr.spotmarine.util.Units
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import fr.spotmarine.data.Grid
import fr.spotmarine.data.Spot
import fr.spotmarine.util.Fmt
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.ceil
import kotlin.math.hypot


/**
 * Champ météo coloré : les valeurs de la grille sont interpolées (bilinéaire) dans un petit bitmap
 * semi-transparent étiré sur l'emprise de la grille, puis des flèches de direction sont dessinées.
 * Tout est calculé une fois par changement d'échéance / calque : le rendu à chaque frame est un simple drawBitmap.
 */
class FieldOverlay(ctx: Context, private val onSpotTap: (Spot) -> Unit) : Overlay() {
    private val d = ctx.resources.displayMetrics.density
    private var grid: Grid? = null
    private var step = 0
    var layer = Layer.WIND
        private set
    var spots: List<Spot> = emptyList()
    var activeSpotId: String? = null

    private var bmp: Bitmap? = null
    private var values: DoubleArray? = null
    private var dirs: DoubleArray? = null

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 255, 255); style = Paint.Style.STROKE
        strokeWidth = 1.6f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 10.5f * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true
        setShadowLayer(2f * d, 0f, 0f, Color.BLACK)
    }
    private val spotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val spotActive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4FD8EB") }
    private val spotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10141A"); style = Paint.Style.STROKE; strokeWidth = 2f * d
    }
    private val spotText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 11.5f * d; isFakeBoldText = true
        setShadowLayer(3f * d, 0f, 0f, Color.BLACK)
    }
    private val arrow = Path().apply {
        val l = 8f * d; val hw = 3.5f * d
        moveTo(0f, l); lineTo(0f, -l)
        moveTo(-hw, -l + hw * 1.3f); lineTo(0f, -l); lineTo(hw, -l + hw * 1.3f)
    }
    private val p1 = Point()
    private val p2 = Point()
    private val pt = Point()
    private val rect = RectF()

    fun set(grid: Grid?, step: Int, layer: Layer) {
        this.grid = grid; this.step = step; this.layer = layer
        rebuild()
    }

    private fun rebuild() {
        val g = grid
        val f = if (g == null) null else FieldRenderer.render(g, step, layer)
        bmp?.recycle()
        bmp = f?.bitmap; values = f?.values; dirs = f?.dirs
    }

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val g = grid
        val pj = map.projection
        if (g != null && bmp != null) {
            pj.toPixels(GeoPoint(g.lats.last(), g.lons.first()), p1)
            pj.toPixels(GeoPoint(g.lats.first(), g.lons.last()), p2)
            rect.set(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat())
            c.drawBitmap(bmp!!, null, rect, bmpPaint)

            val spacing = (p2.x - p1.x).toFloat() / (g.cols - 1)
            val stride = maxOf(1, ceil(34 * d / spacing).toInt())
            val showValues = spacing * stride >= 54 * d
            val v = values; val dr = dirs
            for (r in 0 until g.rows step stride) for (col in 0 until g.cols step stride) {
                val i = r * g.cols + col
                pj.toPixels(GeoPoint(g.lats[r], g.lons[col]), pt)
                if (pt.x < -40 || pt.y < -40 || pt.x > c.width + 40 || pt.y > c.height + 40) continue
                if (dr != null && !dr[i].isNaN()) {
                    c.save()
                    c.translate(pt.x.toFloat(), pt.y.toFloat())
                    c.rotate(((dr[i] + 180) % 360).toFloat())
                    c.drawPath(arrow, arrowPaint)
                    c.restore()
                }
                if (showValues && v != null && !v[i].isNaN()) {
                    val txt = when (layer) { Layer.WAVE, Layer.RAIN -> Fmt.one(v[i]); Layer.WIND -> Units.n(v[i]); else -> Fmt.int(v[i]) }
                    c.drawText(txt, pt.x.toFloat(), pt.y + 20 * d, valuePaint)
                }
            }
        }
        for (s in spots) {
            pj.toPixels(GeoPoint(s.lat, s.lon), pt)
            val active = s.id == activeSpotId
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), (if (active) 6.5f else 5f) * d, if (active) spotActive else spotFill)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), (if (active) 6.5f else 5f) * d, spotStroke)
            if (map.zoomLevelDouble >= 8.5 || active) {
                c.drawText(s.name, pt.x + 9 * d, pt.y + 4 * d, spotText)
            }
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        val pj = map.projection
        var best: Spot? = null
        var bestD = 28 * d
        for (s in spots) {
            pj.toPixels(GeoPoint(s.lat, s.lon), pt)
            val dist = hypot(pt.x - e.x, pt.y - e.y)
            if (dist < bestD) { bestD = dist; best = s }
        }
        best?.let { onSpotTap(it); return true }
        return false
    }

    override fun onDetach(mapView: MapView?) {
        bmp?.recycle(); bmp = null
    }
}
