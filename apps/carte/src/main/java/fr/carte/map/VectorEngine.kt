package fr.carte.map

import android.content.Context
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import fr.carte.data.MapStyle
import fr.carte.data.Online
import fr.carte.data.Place
import fr.carte.net.TrustBundle
import fr.suite.core.map.SharedTiles
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textOptional
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Carte vectorielle MapLibre (OpenGL) : fine et fluide, mais lourde pour les vieux téléphones. */
class VectorEngine(ctx: Context, private val colors: MapColors, lat: Double, lon: Double, zoom: Double) : MapEngine {
    private val mv: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private val pending = ArrayList<() -> Unit>()
    private val density = ctx.resources.displayMetrics.density
    override var listener: MapEngine.Listener? = null
    private var me: Triple<Double, Double, Float?>? = null

    init {
        init(ctx.applicationContext)
        mv = MapView(ctx)
        mv.getMapAsync { m -> setup(m, lat, lon, zoom) }
    }

    override val view get() = mv

    private fun setup(m: MapLibreMap, lat: Double, lon: Double, zoom: Double) {
        map = m
        m.uiSettings.apply {
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
            isCompassEnabled = false
            isLogoEnabled = false
            attributionGravity = Gravity.BOTTOM or Gravity.START
            setAttributionMargins((8 * density).toInt(), 0, 0, (8 * density).toInt())
        }
        m.setMaxZoomPreference(19.0)
        // MapLibre compte ses zooms en tuiles de 512 : un cran de moins qu'une carte classique pour la même vue.
        m.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom - 1).build()
        m.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) listener?.onUserGesture()
        }
        m.addOnCameraMoveListener { updateAccuracy() }
        m.addOnMapLongClickListener { ll -> listener?.onLongPress(ll.latitude, ll.longitude); true }
        m.addOnMapClickListener { ll ->
            val p = m.projection.toScreenLocation(ll)
            val r = 20 * density
            val hit = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), PLACE_DOTS, PLACE_LABELS)
            listener?.onTap(ll.latitude, ll.longitude, hit.firstOrNull()?.getNumberProperty("id")?.toLong()) == true
        }
        m.setStyle(Style.Builder().fromUri(MapStyle.url(colors.dark))) { st ->
            style = st
            decorate(st)
            val run = pending.toList()
            pending.clear()
            run.forEach { it() }
        }
    }

    private fun decorate(st: Style) {
        listOf(SRC_ROUTE, SRC_TRACK, SRC_REC, SRC_PLACES, SRC_PIN, SRC_STOPS, SRC_ME).forEach { st.addSource(GeoJsonSource(it)) }
        fun line(id: String, src: String, color: Int, width: Float) = LineLayer(id, src).withProperties(
            lineColor(color), lineWidth(width), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        )
        st.addLayer(line(TRACK_LINE, SRC_TRACK, colors.track, 4.5f))
        st.addLayer(line(ROUTE_CASING, SRC_ROUTE, colors.halo, 9f))
        st.addLayer(line(ROUTE_LINE, SRC_ROUTE, colors.accent, 5.5f))
        st.addLayer(line(REC_LINE, SRC_REC, colors.track, 4.5f))
        st.addLayer(CircleLayer(PLACE_DOTS, SRC_PLACES).withProperties(
            circleRadius(6f), circleColor(colors.accent), circleStrokeColor(colors.halo), circleStrokeWidth(2f),
        ))
        st.addLayer(SymbolLayer(PLACE_LABELS, SRC_PLACES).withProperties(
            textField(Expression.get("name")), textFont(arrayOf(FONT)), textSize(12.5f),
            textColor(colors.text), textHaloColor(colors.halo), textHaloWidth(1.5f),
            textAnchor(Property.TEXT_ANCHOR_LEFT), textOffset(arrayOf(0.9f, 0f)), textOptional(true),
        ))
        st.addLayer(CircleLayer(PIN, SRC_PIN).withProperties(
            circleRadius(9f), circleColor(colors.accent), circleStrokeColor(colors.halo), circleStrokeWidth(3f),
        ))
        st.addLayer(CircleLayer(STOP_DOTS, SRC_STOPS).withProperties(
            circleRadius(11f), circleColor(colors.accent), circleStrokeColor(colors.halo), circleStrokeWidth(2.5f),
        ))
        st.addLayer(SymbolLayer(STOP_LABELS, SRC_STOPS).withProperties(
            textField(Expression.get("label")), textFont(arrayOf(FONT_BOLD)), textSize(12f), textColor(colors.onAccent),
            textAllowOverlap(true), textIgnorePlacement(true),
        ))
        st.addLayer(CircleLayer(ME_HALO, SRC_ME).withProperties(
            circleRadius(0f), circleColor(colors.me), circleOpacity(0.15f), circleStrokeColor(colors.me), circleStrokeWidth(1f),
        ))
        st.addLayer(CircleLayer(ME_DOT, SRC_ME).withProperties(
            circleRadius(7f), circleColor(colors.me), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(2.5f),
        ))
    }

    override fun ready(f: () -> Unit) { if (style != null) f() else pending += f }

    private fun source(id: String) = style?.getSourceAs<GeoJsonSource>(id)

    private fun lineOf(points: List<DoubleArray>) =
        if (points.size < 2) FeatureCollection.fromFeatures(emptyList())
        else FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it[0], it[1]) })))

    override fun center() = map?.cameraPosition?.target?.let { it.latitude to it.longitude }
    override fun zoom() = (map?.cameraPosition?.zoom ?: 0.0) + 1

    override fun moveTo(lat: Double, lon: Double, zoom: Double?, animate: Boolean) {
        val m = map ?: return
        val u = if (zoom == null) CameraUpdateFactory.newLatLng(LatLng(lat, lon)) else CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom - 1)
        if (animate) m.animateCamera(u, 600) else m.moveCamera(u)
    }

    override fun fit(points: List<DoubleArray>, top: Int, bottom: Int) {
        val m = map ?: return
        if (points.isEmpty()) return
        if (points.size == 1) { moveTo(points[0][1], points[0][0], 16.0); return }
        val b = LatLngBounds.Builder().apply { points.forEach { include(LatLng(it[1], it[0])) } }.build()
        val pad = (32 * density).toInt()
        val (t, bt) = fitMargins(mv.height, top, bottom, pad)
        runCatching { m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, pad, t, pad, bt)) }
    }

    override fun bounds(): DoubleArray? {
        val m = map ?: return null
        if (mv.width == 0) return null
        val b = m.projection.visibleRegion.latLngBounds
        return doubleArrayOf(b.latitudeNorth, b.latitudeSouth, b.longitudeEast, b.longitudeWest)
    }

    override fun setRoute(points: List<DoubleArray>) = ready { source(SRC_ROUTE)?.setGeoJson(lineOf(points)) }
    override fun setTrack(points: List<DoubleArray>) = ready { source(SRC_TRACK)?.setGeoJson(lineOf(points)) }
    override fun setRecording(points: List<DoubleArray>) = ready { source(SRC_REC)?.setGeoJson(lineOf(points)) }

    override fun setPlaces(places: List<Place>) = ready {
        source(SRC_PLACES)?.setGeoJson(FeatureCollection.fromFeatures(places.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addNumberProperty("id", p.id)
                addStringProperty("name", p.name)
            }
        }))
    }

    override fun setPin(lat: Double?, lon: Double?) = ready {
        source(SRC_PIN)?.setGeoJson(
            if (lat == null || lon == null) FeatureCollection.fromFeatures(emptyList())
            else FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(lon, lat))),
        )
    }

    override fun setStops(stops: List<StopMark>) = ready {
        source(SRC_STOPS)?.setGeoJson(FeatureCollection.fromFeatures(stops.map { s ->
            Feature.fromGeometry(Point.fromLngLat(s.lon, s.lat)).apply { addStringProperty("label", s.label) }
        }))
    }

    override fun setMe(lat: Double, lon: Double, accuracy: Float?) {
        me = Triple(lat, lon, accuracy)
        ready {
            source(SRC_ME)?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(lon, lat)))
            updateAccuracy()
        }
    }

    private fun updateAccuracy() {
        val (lat, _, acc) = me ?: return
        val m = map ?: return
        val mpp = m.projection.getMetersPerPixelAtLatitude(lat)
        val px = if (acc != null && mpp > 0) (acc / mpp / density).toFloat() else 0f
        style?.getLayer(ME_HALO)?.setProperties(circleRadius(px.coerceAtMost(2000f)))
    }

    override fun onCreate(saved: Bundle?) = mv.onCreate(saved)
    override fun onStart() = mv.onStart()
    override fun onResume() = mv.onResume()
    override fun onPause() = mv.onPause()
    override fun onStop() = mv.onStop()
    override fun onDestroy() = mv.onDestroy()
    override fun onSaveInstanceState(out: Bundle) = mv.onSaveInstanceState(out)
    override fun onLowMemory() = mv.onLowMemory()

    companion object {
        private const val FONT = "Noto Sans Regular"
        private const val SRC_ROUTE = "carte-route"
        private const val SRC_TRACK = "carte-track"
        private const val SRC_REC = "carte-rec"
        private const val SRC_PLACES = "carte-places"
        private const val SRC_PIN = "carte-pin"
        private const val SRC_ME = "carte-me"
        private const val SRC_STOPS = "carte-stops"
        private const val STOP_DOTS = "carte-stop-dots"
        private const val STOP_LABELS = "carte-stop-labels"
        private const val FONT_BOLD = "Noto Sans Bold"
        private const val TRACK_LINE = "carte-track-line"
        private const val ROUTE_CASING = "carte-route-casing"
        private const val ROUTE_LINE = "carte-route-line"
        private const val REC_LINE = "carte-rec-line"
        private const val PLACE_DOTS = "carte-place-dots"
        private const val PLACE_LABELS = "carte-place-labels"
        private const val PIN = "carte-pin-dot"
        private const val ME_HALO = "carte-me-halo"
        private const val ME_DOT = "carte-me-dot"

        @Volatile private var initialized = false

        /**
         * MapLibre n'est chargé que pour la carte vectorielle. Ses requêtes OpenFreeMap passent par le
         * stockage commun (pas de second cache MapLibre) ; racines ajoutées pour Android 6.
         */
        fun init(ctx: Context) {
            if (initialized) return
            MapLibre.getInstance(ctx)
            val client = OkHttpClient.Builder()
            val tm = TrustBundle.trustManager
            val sf = TrustBundle.socketFactory
            if (tm != null && sf != null) client.sslSocketFactory(sf, tm)
            client.addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", Online.USER_AGENT).build())
            }
            client.addInterceptor(SharedTiles.interceptor(ctx))
            HttpRequestUtil.setOkHttpClient(client.build())
            OfflineManager.getInstance(ctx).setMaximumAmbientCacheSize(0, null)
            initialized = true
        }
    }
}
