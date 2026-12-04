package fr.spotmarine.ui.map

import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import fr.spotmarine.R
import fr.spotmarine.data.Grid
import fr.spotmarine.data.Spot
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import fr.suite.core.map.EsriTiles
import fr.suite.core.map.SharedTiles
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.TilesOverlay

/**
 * Carte raster (osmdroid + tuiles Esri à la densité de l'écran) : légère, adaptée aux vieux téléphones.
 * Tuiles lues dans le stockage commun de la suite (app Carte) quand elle est installée.
 */
class MapFragment : BaseMapFragment(R.layout.fragment_map) {
    private var map: MapView? = null
    private lateinit var field: FieldOverlay

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val bg = ContextCompat.getColor(ctx, R.color.bg)
        val density = resources.displayMetrics.density
        val dark = fr.suite.core.ui.Theme.isDark(ctx)
        val m = view.findViewById<MapView>(R.id.map)
        map = m
        m.apply {
            setTileProvider(SharedTiles.rasterProvider(ctx, EsriTiles.base(dark, density, 3, 13)))
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = false // tuiles déjà rendues à la densité de l'écran
            minZoomLevel = 4.0
            maxZoomLevel = 12.0
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(80.0, -80.0, 0)
            overlayManager.tilesOverlay.loadingBackgroundColor = bg
            overlayManager.tilesOverlay.loadingLineColor = bg
            setBackgroundColor(bg)
            controller.setZoom(vm.prefs.mapZoom)
            controller.setCenter(GeoPoint(vm.prefs.mapLat, vm.prefs.mapLon))
            // Recharge la grille une fois le geste terminé (pas à chaque image du défilement).
            addMapListener(DelayedMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { idle(); return false }
                override fun onZoom(event: ZoomEvent?): Boolean { idle(); return false }
            }, 600))
        }
        field = FieldOverlay(ctx) { openSpot(it) }
        m.overlays.add(field)
        // Étiquettes (villes, côtes) au-dessus du champ coloré pour rester lisibles
        m.overlays.add(TilesOverlay(SharedTiles.rasterProvider(ctx, EsriTiles.labels(dark, density, 3, 13)), ctx).apply {
            loadingBackgroundColor = Color.TRANSPARENT
            loadingLineColor = Color.TRANSPARENT
        })
        m.overlays.add(CopyrightOverlay(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, R.color.muted))
            setAlignBottom(false); setAlignRight(true)
        })
        setupControls(view)
        // La vue n'a sa taille qu'après la mise en page : on attend pour calculer la zone visible.
        m.post { if (!isHidden) refresh(false) }
    }

    private fun idle() {
        val m = map ?: return
        onCameraIdle(m.mapCenter.latitude, m.mapCenter.longitude, m.zoomLevelDouble)
    }

    override fun visibleBounds(): DoubleArray? {
        val m = map ?: return null
        if (m.width == 0 || m.height == 0) return null
        val bb = m.boundingBox
        return doubleArrayOf(bb.latNorth, bb.latSouth, bb.lonEast, bb.lonWest)
    }

    override fun showField(grid: Grid?, step: Int, layer: Layer) {
        field.set(grid, step, layer)
        map?.invalidate()
    }

    override fun showSpots(spots: List<Spot>, activeId: String) {
        field.spots = spots
        field.activeSpotId = activeId
        map?.invalidate()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        val m = map ?: return
        if (hidden) m.onPause() else { m.onResume(); m.post { refresh(false) } }
    }

    override fun onResume() { super.onResume(); if (!isHidden) map?.onResume() }

    override fun onPause() {
        super.onPause()
        map?.let { idle(); it.onPause() }
    }

    override fun onDestroyView() {
        map?.onDetach()
        map = null
        super.onDestroyView()
    }
}
