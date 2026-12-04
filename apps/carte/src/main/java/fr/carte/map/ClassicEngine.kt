package fr.carte.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.os.Bundle
import android.view.MotionEvent
import fr.carte.data.Place
import fr.suite.core.map.EsriTiles
import fr.suite.core.map.SharedTiles
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.hypot

/**
 * Carte classique : images Esri grises (fond + noms) dessinées par osmdroid, sans OpenGL. Légère,
 * elle tourne sur les vieux téléphones. Tuiles lues dans le stockage commun de la suite.
 */
@SuppressLint("ClickableViewAccessibility")
class ClassicEngine(private val ctx: Context, private val colors: MapColors, lat: Double, lon: Double, zoom: Double) : MapEngine {
    private val density = ctx.resources.displayMetrics.density
    private val mv: MapView
    override var listener: MapEngine.Listener? = null

    private val routeCasing = line(colors.halo, 9f)
    private val route = line(colors.accent, 5.5f)
    private val track = line(colors.track, 4.5f)
    private val rec = line(colors.track, 4.5f)
    private val marks = Marks()

    init {
        val base = EsriTiles.base(colors.dark, density, 2, MAX_TILE_ZOOM)
        mv = MapView(ctx, SharedTiles.rasterProvider(ctx, base))
        val bg = if (colors.dark) Color.rgb(0x24, 0x24, 0x24) else Color.rgb(0xE8, 0xE8, 0xE8)
        mv.apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = false // tuiles déjà rendues à la densité de l'écran
            minZoomLevel = 3.0
            maxZoomLevel = 18.0 // au-delà du 16, osmdroid agrandit les tuiles du 16
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(85.0, -85.0, 0)
            overlayManager.tilesOverlay.loadingBackgroundColor = bg
            overlayManager.tilesOverlay.loadingLineColor = bg
            setBackgroundColor(bg)
            controller.setZoom(zoom)
            controller.setCenter(GeoPoint(lat, lon))
        }
        // Appui et appui long d'abord (sous les autres calques, qui ne les captent pas).
        mv.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = listener?.onTap(p.latitude, p.longitude, marks.hit(p)) == true
            override fun longPressHelper(p: GeoPoint): Boolean { listener?.onLongPress(p.latitude, p.longitude); return true }
        }))
        // Noms de lieux au-dessus des tracés, pour rester lisibles.
        mv.overlays.add(track)
        mv.overlays.add(routeCasing)
        mv.overlays.add(route)
        mv.overlays.add(rec)
        mv.overlays.add(TilesOverlay(SharedTiles.rasterProvider(ctx, EsriTiles.labels(colors.dark, density, 2, MAX_TILE_ZOOM)), ctx).apply {
            loadingBackgroundColor = Color.TRANSPARENT
            loadingLineColor = Color.TRANSPARENT
        })
        mv.overlays.add(marks)
        mv.overlays.add(CopyrightOverlay(ctx).apply {
            setTextColor(if (colors.dark) Color.LTGRAY else Color.DKGRAY)
            setAlignBottom(true); setAlignRight(false)
        })
        mv.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_MOVE) listener?.onUserGesture()
            false
        }
    }

    override val view get() = mv

    private fun line(color: Int, width: Float) = Polyline(null).apply {
        outlinePaint.color = color
        outlinePaint.strokeWidth = width * density
        outlinePaint.strokeCap = Paint.Cap.ROUND
        outlinePaint.strokeJoin = Paint.Join.ROUND
        outlinePaint.isAntiAlias = true
        infoWindow = null
        // Un appui sur le tracé est un appui sur la carte (sinon osmdroid le garde pour une bulle).
        setOnClickListener { _, _, _ -> false }
    }

    override fun ready(f: () -> Unit) { if (mv.width > 0) f() else mv.post(f) }

    override fun center() = mv.mapCenter.let { it.latitude to it.longitude }
    override fun zoom() = mv.zoomLevelDouble

    override fun moveTo(lat: Double, lon: Double, zoom: Double?, animate: Boolean) {
        val p = GeoPoint(lat, lon)
        if (animate) mv.controller.animateTo(p, zoom ?: mv.zoomLevelDouble, 600L)
        else { zoom?.let { mv.controller.setZoom(it) }; mv.controller.setCenter(p) }
    }

    override fun fit(points: List<DoubleArray>, top: Int, bottom: Int) = ready {
        if (points.isEmpty()) return@ready
        if (points.size == 1) { moveTo(points[0][1], points[0][0], 16.0); return@ready }
        val box = BoundingBox.fromGeoPoints(points.map { GeoPoint(it[1], it[0]) })
        // Calcul à la main : zoomToBoundingBox d'osmdroid ne prend qu'une marge, la même des quatre côtés ;
        // avec une grande fiche, la place restante devient négative et osmdroid boucle sans fin.
        val pad = (32 * density).toInt()
        val (t, bt) = fitMargins(mv.height, top, bottom, pad)
        val w = (mv.width - 2 * pad).coerceAtLeast(1)
        val h = (mv.height - t - bt).coerceAtLeast(1)
        var z = MapView.getTileSystem().getBoundingBoxZoom(box, w, h)
        if (z.isNaN() || z == Double.MIN_VALUE) z = mv.maxZoomLevel
        z = z.coerceIn(mv.minZoomLevel, mv.maxZoomLevel)
        // Le milieu du cadre au milieu de la place libre, entre la barre du haut et la fiche du bas.
        val c = box.centerWithDateLine
        val size = TileSystem.MapSize(z)
        val y01 = MapView.getTileSystem().getY01FromLatitude(c.latitude, true) + (bt - t) / 2.0 / size
        val lat = MapView.getTileSystem().getLatitudeFromY01(y01.coerceIn(0.0, 1.0), true)
        mv.controller.setZoom(z)
        mv.controller.setCenter(GeoPoint(lat, c.longitude))
    }

    override fun bounds(): DoubleArray? {
        if (mv.width == 0) return null
        val b = mv.boundingBox
        return doubleArrayOf(b.latNorth, b.latSouth, b.lonEast, b.lonWest)
    }

    private fun Polyline.set(points: List<DoubleArray>) {
        setPoints(points.map { GeoPoint(it[1], it[0]) })
        mv.invalidate()
    }

    override fun setRoute(points: List<DoubleArray>) { routeCasing.set(points); route.set(points) }
    override fun setTrack(points: List<DoubleArray>) = track.set(points)
    override fun setRecording(points: List<DoubleArray>) = rec.set(points)
    override fun setPlaces(places: List<Place>) { marks.places = places; mv.invalidate() }
    override fun setPin(lat: Double?, lon: Double?) { marks.pin = if (lat != null && lon != null) GeoPoint(lat, lon) else null; mv.invalidate() }
    override fun setStops(stops: List<StopMark>) { marks.stops = stops; mv.invalidate() }
    override fun setMe(lat: Double, lon: Double, accuracy: Float?) { marks.me = GeoPoint(lat, lon); marks.accuracy = accuracy ?: 0f; mv.invalidate() }

    /** Lieux enregistrés, point choisi et position, dessinés à la main. */
    private inner class Marks : Overlay() {
        var places: List<Place> = emptyList()
        var pin: GeoPoint? = null
        var stops: List<StopMark> = emptyList()
        var me: GeoPoint? = null
        var accuracy = 0f
        private val pt = Point()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f * density }
        private val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f * density; isFakeBoldText = true; textAlign = Paint.Align.CENTER
        }
        private val textHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12.5f * density; style = Paint.Style.STROKE; strokeWidth = 3f * density; strokeJoin = Paint.Join.ROUND
        }

        override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
            if (shadow) return
            val pj = mapView.projection
            text.color = colors.text
            textHalo.color = colors.halo
            for (p in places) {
                pj.toPixels(GeoPoint(p.lat, p.lon), pt)
                dot(c, 6f, colors.accent, colors.halo, 2f)
                if (mapView.zoomLevelDouble >= 11) {
                    val x = pt.x + 11 * density
                    val y = pt.y + 4.5f * density
                    c.drawText(p.name, x, y, textHalo)
                    c.drawText(p.name, x, y, text)
                }
            }
            pin?.let { pj.toPixels(it, pt); dot(c, 9f, colors.accent, colors.halo, 3f) }
            badge.color = colors.onAccent
            for (s in stops) {
                pj.toPixels(GeoPoint(s.lat, s.lon), pt)
                dot(c, 11f, colors.accent, colors.halo, 2.5f)
                c.drawText(s.label, pt.x.toFloat(), pt.y - (badge.ascent() + badge.descent()) / 2, badge)
            }
            me?.let {
                pj.toPixels(it, pt)
                val r = pj.metersToPixels(accuracy, it.latitude, mapView.zoomLevelDouble)
                if (r > 8 * density) {
                    fill.color = colors.me; fill.alpha = 38
                    c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, fill)
                    stroke.color = colors.me; stroke.alpha = 160; stroke.strokeWidth = density
                    c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, stroke)
                }
                dot(c, 7f, colors.me, Color.WHITE, 2.5f)
            }
        }

        private fun dot(c: Canvas, radius: Float, color: Int, ring: Int, ringWidth: Float) {
            fill.color = color; fill.alpha = 255
            ringPaint.color = ring
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), (radius + ringWidth / 2) * density, ringPaint)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), (radius - ringWidth / 2) * density, fill)
        }

        /** Lieu enregistré sous le doigt (à 20 dp près). */
        fun hit(g: GeoPoint): Long? {
            val pj = mv.projection
            val touch = Point().also { pj.toPixels(g, it) }
            return places.minByOrNull { p -> pj.toPixels(GeoPoint(p.lat, p.lon), pt); hypot((pt.x - touch.x).toDouble(), (pt.y - touch.y).toDouble()) }
                ?.takeIf { p -> pj.toPixels(GeoPoint(p.lat, p.lon), pt); hypot((pt.x - touch.x).toDouble(), (pt.y - touch.y).toDouble()) < 20 * density }
                ?.id
        }
    }

    override fun onCreate(saved: Bundle?) {}
    override fun onStart() {}
    override fun onResume() = mv.onResume()
    override fun onPause() = mv.onPause()
    override fun onStop() {}
    override fun onDestroy() = mv.onDetach()
    override fun onSaveInstanceState(out: Bundle) {}
    override fun onLowMemory() {}

    companion object {
        private const val MAX_TILE_ZOOM = fr.suite.core.map.TileUrls.ESRI_MAX
    }
}
