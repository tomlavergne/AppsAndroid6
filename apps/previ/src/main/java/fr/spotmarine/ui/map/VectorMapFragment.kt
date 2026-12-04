package fr.spotmarine.ui.map

import fr.spotmarine.util.Units
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import fr.spotmarine.R
import fr.spotmarine.data.Grid
import fr.spotmarine.data.Spot
import fr.spotmarine.net.TrustBundle
import fr.spotmarine.util.Fmt
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.step
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.backgroundColor
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconPadding
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.rasterFadeDuration
import org.maplibre.android.style.layers.PropertyFactory.rasterOpacity
import org.maplibre.android.style.layers.PropertyFactory.rasterResampling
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
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Carte vectorielle (MapLibre + tuiles OpenStreetMap vectorielles d'OpenFreeMap) : côtes et textes nets
 * à tous les zooms. Le champ coloré est une image géoréférencée posée sous les routes et les noms,
 * le trait de côte est redessiné par-dessus ; flèches, valeurs et spots sont des symboles vectoriels.
 */
class VectorMapFragment : BaseMapFragment(R.layout.fragment_map_vector) {
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var running = false
    private var spots: List<Spot> = emptyList()
    private var activeId = ""
    private var pendingField: Triple<Grid?, Int, Layer>? = null
    private val dark get() = fr.suite.core.ui.Theme.isDark(requireContext())

    override fun onAttach(context: Context) {
        super.onAttach(context)
        init(context.applicationContext)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val mv = view.findViewById<MapView>(R.id.map)
        mapView = mv
        mv.onCreate(savedInstanceState)
        setupControls(view)
        val d = resources.displayMetrics.density
        mv.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                isRotateGesturesEnabled = false
                isTiltGesturesEnabled = false
                isCompassEnabled = false
                isLogoEnabled = false
                attributionGravity = Gravity.TOP or Gravity.END
                setAttributionMargins(0, (72 * d).toInt(), (8 * d).toInt(), 0)
            }
            m.setMinZoomPreference(3.0)
            m.setMaxZoomPreference(12.0)
            // MapLibre compte ses zooms en tuiles de 512 : un cran de moins qu'osmdroid pour la même vue.
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(vm.prefs.mapLat, vm.prefs.mapLon))
                .zoom(vm.prefs.mapZoom - 1)
                .build()
            m.addOnCameraIdleListener {
                val cp = m.cameraPosition
                val t = cp.target ?: return@addOnCameraIdleListener
                onCameraIdle(t.latitude, t.longitude, cp.zoom + 1)
            }
            m.addOnMapClickListener { ll ->
                val p = m.projection.toScreenLocation(ll)
                val r = 28 * d
                val hit = m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), SPOT_DOTS)
                val id = hit.firstOrNull()?.getStringProperty("id")
                val spot = spots.firstOrNull { it.id == id } ?: return@addOnMapClickListener false
                openSpot(spot)
                true
            }
            m.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { st ->
                style = st
                decorate(st)
                pendingField?.let { (g, s, l) -> showField(g, s, l) } ?: redraw()
                showSpots(spots, activeId)
                refresh(false)
            }
        }
    }

    /** Couleurs de l'app, image de flèche, couches du champ, du trait de côte, des flèches et des spots. */
    private fun decorate(st: Style) {
        if (dark) {
            // Style sombre recoloré aux teintes de l'app ; le style clair (positron) est gardé tel quel
            st.getLayer("background")?.setProperties(backgroundColor("#1C2128"))
            st.getLayer("water")?.setProperties(fillColor("#10141A"))
        }
        st.addImage(ARROW, arrowBitmap())

        // Trait de côte vectoriel au-dessus du champ (ajouté avec le champ, voir ensureField)
        st.addSource(GeoJsonSource(POINTS))
        st.addSource(GeoJsonSource(SPOTS))

        val arrows = SymbolLayer(ARROWS, POINTS).withProperties(
            iconImage(switchCase(has("rot"), literal(ARROW), literal(""))),
            iconRotate(get("rot")),
            iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            iconAllowOverlap(false),
            iconPadding(6f),
            textField(step(zoom(), literal(""), stop(5.5, get("v")))),
            textFont(arrayOf(FONT)),
            textSize(11f),
            textColor(Color.WHITE),
            textHaloColor(Color.BLACK),
            textHaloWidth(1.2f),
            textOffset(arrayOf(0f, 1.5f)),
            textOptional(true),
        )
        addBelowLabels(st, arrows)

        st.addLayer(CircleLayer(SPOT_DOTS, SPOTS).withProperties(
            circleRadius(switchCase(eq(get("active"), true), literal(6.5f), literal(5f))),
            circleColor(switchCase(eq(get("active"), true), literal("#4FD8EB"), literal("#FFFFFF"))),
            circleStrokeColor("#10141A"),
            circleStrokeWidth(2f),
        ))
        st.addLayer(spotLabels(SPOT_LABEL_ACTIVE).withFilter(eq(get("active"), true)))
        st.addLayer(spotLabels(SPOT_LABELS).withFilter(eq(get("active"), false)).apply { minZoom = 7.5f })
    }

    private fun spotLabels(id: String) = SymbolLayer(id, SPOTS).withProperties(
        textField(get("name")),
        textFont(arrayOf(FONT)),
        textSize(12.5f),
        textColor(Color.WHITE),
        textHaloColor(Color.BLACK),
        textHaloWidth(1.5f),
        textAnchor(Property.TEXT_ANCHOR_LEFT),
        textOffset(arrayOf(0.9f, 0f)),
        textAllowOverlap(true),
        textIgnorePlacement(true),
    )

    /** Insère une couche sous les noms de lieux (pour qu'ils restent au-dessus de tout). */
    private fun addBelowLabels(st: Style, layer: org.maplibre.android.style.layers.Layer) {
        // Premiers noms de lieux (couche « place »), quel que soit le nom donné par le style
        val firstLabel = st.layers.firstOrNull { it is SymbolLayer && it.sourceLayer == "place" }?.id
        if (firstLabel != null) st.addLayerBelow(layer, firstLabel) else st.addLayer(layer)
    }

    override fun showField(grid: Grid?, step: Int, layer: Layer) {
        val st = style
        if (st == null) { pendingField = Triple(grid, step, layer); return }
        pendingField = null
        val f = grid?.let { FieldRenderer.render(it, step, layer) }
        val points = st.getSourceAs<GeoJsonSource>(POINTS)
        if (f == null) {
            st.getLayer(FIELD)?.setProperties(visibility(Property.NONE))
            points?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val quad = LatLngQuad(
            LatLng(f.latN, f.lonW), LatLng(f.latN, f.lonE),
            LatLng(f.latS, f.lonE), LatLng(f.latS, f.lonW),
        )
        val src = st.getSourceAs<ImageSource>(FIELD_SRC)
        if (src == null) {
            st.addSource(ImageSource(FIELD_SRC, quad, f.bitmap))
            val raster = RasterLayer(FIELD, FIELD_SRC).withProperties(
                rasterOpacity(1f), rasterFadeDuration(0f), rasterResampling(Property.RASTER_RESAMPLING_LINEAR),
            )
            // Sous les cours d'eau, routes et noms ; au-dessus des fonds terre / mer
            if (st.getLayer("waterway") != null) st.addLayerBelow(raster, "waterway") else addBelowLabels(st, raster)
            st.addLayerAbove(
                LineLayer(COAST, "openmaptiles").withSourceLayer("water").withProperties(
                    lineColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.map_coast)),
                    lineWidth(0.9f), lineOpacity(0.6f),
                ),
                FIELD,
            )
        } else {
            src.setCoordinates(quad)
            src.setImage(f.bitmap)
        }
        st.getLayer(FIELD)?.setProperties(visibility(Property.VISIBLE))

        // Un symbole par point de grille ; MapLibre masque ceux qui se chevauchent selon le zoom.
        val g = grid
        val features = ArrayList<Feature>(g.rows * g.cols)
        for (r in 0 until g.rows) for (c in 0 until g.cols) {
            val i = r * g.cols + c
            val v = f.values[i]
            val dir = f.dirs?.get(i)
            if (v.isNaN() && (dir == null || dir.isNaN())) continue
            val ft = Feature.fromGeometry(Point.fromLngLat(g.lons[c], g.lats[r]))
            if (dir != null && !dir.isNaN()) ft.addNumberProperty("rot", (dir + 180) % 360)
            if (!v.isNaN()) ft.addStringProperty("v", when (layer) { Layer.WAVE, Layer.RAIN -> Fmt.one(v); Layer.WIND -> Units.n(v); else -> Fmt.int(v) })
            features += ft
        }
        points?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    override fun showSpots(spots: List<Spot>, activeId: String) {
        this.spots = spots
        this.activeId = activeId
        val src = style?.getSourceAs<GeoJsonSource>(SPOTS) ?: return
        src.setGeoJson(FeatureCollection.fromFeatures(spots.map { s ->
            Feature.fromGeometry(Point.fromLngLat(s.lon, s.lat)).apply {
                addStringProperty("id", s.id)
                addStringProperty("name", s.name)
                addBooleanProperty("active", s.id == activeId)
            }
        }))
    }

    override fun visibleBounds(): DoubleArray? {
        val m = map ?: return null
        val mv = mapView ?: return null
        if (mv.width == 0 || mv.height == 0) return null
        val b = m.projection.visibleRegion.latLngBounds
        return doubleArrayOf(b.latitudeNorth, b.latitudeSouth, b.longitudeEast, b.longitudeWest)
    }

    /** Flèche blanche pointant vers le nord, tournée par MapLibre selon la direction. */
    private fun arrowBitmap(): Bitmap {
        val d = resources.displayMetrics.density
        val size = (24 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 255, 255, 255); style = Paint.Style.STROKE
            strokeWidth = 1.8f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            setShadowLayer(1.5f * d, 0f, 0f, Color.argb(160, 0, 0, 0))
        }
        val cx = size / 2f; val l = 8f * d; val hw = 3.5f * d
        val path = Path().apply {
            moveTo(cx, cx + l); lineTo(cx, cx - l)
            moveTo(cx - hw, cx - l + hw * 1.3f); lineTo(cx, cx - l); lineTo(cx + hw, cx - l + hw * 1.3f)
        }
        c.drawPath(path, p)
        return bmp
    }

    // --- Cycle de vie de la MapView : actif seulement quand l'onglet est visible ---

    private fun updateRunning() {
        val mv = mapView ?: return
        val shouldRun = isResumed && !isHidden
        if (shouldRun && !running) { mv.onStart(); mv.onResume(); running = true }
        else if (!shouldRun && running) { mv.onPause(); mv.onStop(); running = false }
    }

    override fun onResume() { super.onResume(); updateRunning() }
    override fun onPause() { updateRunning(); super.onPause() }

    override fun onHiddenChanged(hidden: Boolean) {
        updateRunning()
        if (!hidden) refresh(false)
    }

    override fun onLowMemory() { super.onLowMemory(); mapView?.onLowMemory() }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView?.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        mapView?.let { if (running) { it.onPause(); it.onStop() }; it.onDestroy() }
        running = false
        mapView = null; map = null; style = null
        super.onDestroyView()
    }

    companion object {
        private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
        private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
        private const val FONT = "Noto Sans Regular"
        private const val FIELD_SRC = "vigie-field-src"
        private const val FIELD = "vigie-field"
        private const val COAST = "vigie-coast"
        private const val POINTS = "vigie-points"
        private const val ARROWS = "vigie-arrows"
        private const val ARROW = "vigie-arrow"
        private const val SPOTS = "vigie-spots"
        private const val SPOT_DOTS = "vigie-spot-dots"
        private const val SPOT_LABELS = "vigie-spot-labels"
        private const val SPOT_LABEL_ACTIVE = "vigie-spot-label-active"

        @Volatile private var initialized = false

        /**
         * Initialise MapLibre une fois, avec un client HTTP qui connaît les racines ajoutées pour Android 6
         * et passe par le stockage de carte commun (app Carte) quand il existe.
         */
        fun init(ctx: Context) {
            if (initialized) return
            MapLibre.getInstance(ctx)
            val tm = TrustBundle.trustManager
            val sf = TrustBundle.socketFactory
            if (tm != null && sf != null) {
                HttpRequestUtil.setOkHttpClient(
                    OkHttpClient.Builder().sslSocketFactory(sf, tm).addInterceptor(fr.suite.core.map.SharedTiles.interceptor(ctx)).build(),
                )
            } else {
                HttpRequestUtil.setOkHttpClient(OkHttpClient.Builder().addInterceptor(fr.suite.core.map.SharedTiles.interceptor(ctx)).build())
            }
            // Avec Carte, les tuiles sont gardées une seule fois dans son stockage commun : pas de second cache ici.
            if (fr.suite.core.map.SharedTiles.available(ctx)) {
                org.maplibre.android.offline.OfflineManager.getInstance(ctx).setMaximumAmbientCacheSize(0, null)
            }
            initialized = true
        }
    }
}
