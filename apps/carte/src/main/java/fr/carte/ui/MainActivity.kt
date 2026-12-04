package fr.carte.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.carte.App
import fr.carte.R
import fr.carte.data.Found
import fr.carte.data.Guide
import fr.carte.data.Geo
import fr.carte.data.Mode
import fr.carte.data.Online
import fr.carte.data.Place
import fr.carte.data.Plan
import fr.carte.data.Stop
import fr.carte.data.Route
import fr.carte.map.ClassicEngine
import fr.carte.map.MapColors
import fr.carte.map.MapEngine
import fr.carte.map.StopMark
import fr.carte.map.VectorEngine
import fr.carte.share.Zones
import fr.carte.databinding.ActivityMainBinding
import fr.carte.databinding.ItemStopBinding
import fr.carte.net.Http
import fr.carte.track.Recording
import fr.carte.track.TrackService
import fr.suite.core.ui.Accent
import fr.suite.core.ui.Theme
import java.text.Normalizer
import java.util.concurrent.Executors
import kotlin.math.max

/** La carte plein écran : position, recherche, lieux, itinéraires, trajets. */
class MainActivity : AppCompatActivity(), LocationListener {
    private lateinit var b: ActivityMainBinding
    private val app get() = App.instance
    private val db get() = app.db
    private val prefs get() = app.prefs
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var map: MapEngine
    private var accent = Color.WHITE
    private val dark get() = Theme.isDark(this)

    /** Lieu affiché dans la fiche. */
    private data class Sel(val name: String, val detail: String, val lat: Double, val lon: Double, val place: Place? = null)
    private var sel: Sel? = null
    private var route: Route? = null
    private var shownTrack = 0L

    private var me: Location? = null
    private var following = false
    private var listening: LocationManager? = null
    private var pendingAfterPermission: (() -> Unit)? = null

    private val results = RowAdapter(::pick)
    private var searchSeq = 0
    private val searchLater = Runnable { search(b.search.text.toString().trim()) }

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val then = pendingAfterPermission
        pendingAfterPermission = null
        if (r.values.any { it }) {
            startLocation()
            then?.invoke()
        } else if (then != null) {
            Toast.makeText(this, "Sans accès à la position, la carte ne peut pas te situer.", Toast.LENGTH_LONG).show()
        }
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    // ------------------------------------------------------------------ cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        accent = MaterialColors.getColor(b.root, androidx.appcompat.R.attr.colorPrimary)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setupMap(savedInstanceState)

        setupSearch()
        setupSheets()
        b.menu.setOnClickListener { showMenu() }
        b.locate.setOnClickListener { locate() }
        b.record.setOnClickListener { withLocation { startRecording() } }
        b.recPause.setOnClickListener { TrackService.send(this, if (Recording.paused) TrackService.ACTION_RESUME else TrackService.ACTION_PAUSE) }
        b.recStop.setOnClickListener { confirmStop() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    guiding -> stopGuide()
                    b.resultsCard.isVisible -> closeSearch()
                    picking >= 0 -> cancelPick()
                    b.sheet.isVisible -> clearSelection()
                    b.routeCard.isVisible -> closeRoute()
                    b.trackCard.isVisible -> closeTrack()
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })

        savedInstanceState?.getStringArrayList(STATE_PLAN)?.let { saved ->
            plan.restore(saved)
            resumeGuide = plan.active && savedInstanceState.getBoolean(STATE_GUIDING)
            if (plan.active) map.ready { b.routeCard.isVisible = true; planChanged() }
        }
        if (savedInstanceState == null) handle(intent)
        if (savedInstanceState == null && !hasLocation() && !prefs.askedLocation) {
            prefs.askedLocation = true
            askLocation.launch(LOCATION_PERMS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        map.onStart()
        if (hasLocation()) startLocation()
        Recording.listen(recordingChanged)
        recordingChanged()
        if (::map.isInitialized) map.ready { refreshPlaces() }
    }

    override fun onResume() { super.onResume(); map.onResume() }

    override fun onPause() {
        map.center()?.let { (lat, lon) -> prefs.lat = lat; prefs.lon = lon; prefs.zoom = map.zoom() }
        map.onPause()
        super.onPause()
    }

    override fun onStop() {
        stopLocation()
        Recording.unlisten(recordingChanged)
        map.onStop()
        super.onStop()
    }

    override fun onLowMemory() { super.onLowMemory(); map.onLowMemory() }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        map.onSaveInstanceState(outState)
        if (plan.active) outState.putStringArrayList(STATE_PLAN, plan.save())
        outState.putBoolean(STATE_GUIDING, guiding)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        io.shutdownNow()
        map.onDestroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ carte

    /** Carte vectorielle ou classique selon le choix (classique par défaut sur les téléphones faibles). */
    private fun setupMap(saved: Bundle?) {
        val colors = MapColors(accent, dark, ContextCompat.getColor(this, R.color.track_line))
        map = if (prefs.vectorMap) VectorEngine(this, colors, prefs.lat, prefs.lon, prefs.zoom)
        else ClassicEngine(this, colors, prefs.lat, prefs.lon, prefs.zoom)
        b.mapHost.addView(map.view, 0)
        map.onCreate(saved)
        map.listener = object : MapEngine.Listener {
            override fun onLongPress(lat: Double, lon: Double) {
                if (guiding) return
                if (picking >= 0) { pickOnMap(lat, lon, null); return }
                val s = Sel("Point sur la carte", Geo.coords(lat, lon), lat, lon)
                select(s, move = false)
                reverse(s)
            }

            override fun onTap(lat: Double, lon: Double, placeId: Long?): Boolean {
                if (b.resultsCard.isVisible || b.search.hasFocus()) { closeSearch(); return true }
                if (picking >= 0) { pickOnMap(lat, lon, placeId); return true }
                if (guiding) return false
                val p = placeId?.let { db.place(it) } ?: return false
                select(placeSel(p))
                return true
            }

            override fun onUserGesture() {
                if (!following) return
                following = false
                showLocateIcon()
            }
        }
        map.ready { refreshPlaces() }
    }

    private fun refreshPlaces() = map.setPlaces(db.places())

    private fun fit(points: List<DoubleArray>) {
        // Juste avant l'affichage : les fiches ont alors leur taille finale.
        b.bottom.doOnPreDraw { map.fit(points, b.top.height, b.bottom.height - b.fabs.height) }
    }

    // ------------------------------------------------------------------ position

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Exécute [f] avec l'autorisation de position (demandée au besoin). */
    private fun withLocation(f: () -> Unit) {
        if (hasLocation()) f() else { pendingAfterPermission = f; askLocation.launch(LOCATION_PERMS) }
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (listening != null || !hasLocation()) return
        val lm = getSystemService(LocationManager::class.java) ?: return
        listening = lm
        val providers = lm.getProviders(true)
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (p !in providers) continue
            runCatching { lm.requestLocationUpdates(p, 1000L, 2f, this, Looper.getMainLooper()) }
            runCatching { lm.getLastKnownLocation(p) }.getOrNull()?.let { if (better(it)) onLocationChanged(it) }
        }
    }

    private fun stopLocation() {
        listening?.removeUpdates(this)
        listening = null
    }

    /** Un point réseau imprécis ne remplace pas un point GPS récent. */
    private fun better(l: Location): Boolean {
        val cur = me ?: return true
        if (l.time - cur.time > 10_000) return true
        return !l.hasAccuracy() || !cur.hasAccuracy() || l.accuracy <= cur.accuracy * 1.5f
    }

    override fun onLocationChanged(location: Location) {
        if (!better(location)) return
        val first = me == null
        me = location
        showMe()
        if (waitingForMe && !guiding) computeRoute()
        if (guiding) guideUpdate()
        if (following) map.moveTo(location.latitude, location.longitude, null)
        else if (first && !intentHandled && prefs.firstView) {
            prefs.firstView = false
            map.moveTo(location.latitude, location.longitude, 16.0)
        }
    }

    @Deprecated("Android < 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun showMe() {
        val l = me ?: return
        map.setMe(l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else null)
        showLocateIcon()
    }

    private fun showLocateIcon() {
        b.locate.setImageResource(if (me == null && hasLocation()) R.drawable.ic_location_off else R.drawable.ic_my_location)
        b.locate.imageTintList = android.content.res.ColorStateList.valueOf(
            if (following) accent else MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurface),
        )
    }

    private fun locate() = withLocation {
        val lm = getSystemService(LocationManager::class.java)
        val on = lm != null && (lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
        if (!on) {
            MaterialAlertDialogBuilder(this).setTitle("Localisation coupée")
                .setMessage("Active la localisation du téléphone pour que la carte te situe.")
                .setPositiveButton("Activer") { _, _ -> runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } }
                .setNegativeButton("Annuler", null).show()
            return@withLocation
        }
        following = true
        showLocateIcon()
        val l = me
        if (l == null) {
            Toast.makeText(this, "Recherche de ta position…", Toast.LENGTH_SHORT).show()
            return@withLocation
        }
        map.moveTo(l.latitude, l.longitude, max(map.zoom(), 17.0))
    }

    // ------------------------------------------------------------------ recherche

    private fun setupSearch() {
        b.results.layoutManager = LinearLayoutManager(this)
        b.results.adapter = results
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                b.clear.isVisible = !s.isNullOrEmpty()
                main.removeCallbacks(searchLater)
                if (!b.search.hasFocus()) return
                val q = s.toString().trim()
                if (q.length >= 3) main.postDelayed(searchLater, 500) else showSaved(q)
            }
        })
        b.search.setOnFocusChangeListener { _, has -> if (has && b.search.text.length < 3) showSaved(b.search.text.toString().trim()) }
        b.search.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                main.removeCallbacks(searchLater)
                search(b.search.text.toString().trim())
                hideKeyboard()
                true
            } else false
        }
        b.clear.setOnClickListener {
            b.search.setText("")
            b.search.requestFocus()
            showKeyboard()
        }
    }

    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    private fun savedRows(q: String): List<Row> {
        val f = fold(q)
        // Choix d'un point d'itinéraire : « Ma position » d'abord.
        val mine = if (picking >= 0 && (f.isEmpty() || fold(Stop.MY_POSITION).contains(f)))
            listOf(Row(R.drawable.ic_my_location, Stop.MY_POSITION, "Là où se trouve le téléphone", Stop.mine())) else emptyList()
        return mine + db.places().filter { f.isEmpty() || fold(it.name).contains(f) }
            .map { Row(ListActivity.icon(it.kind), it.name, ListActivity.label(it), it) }
    }

    /** Champ vide : les lieux enregistrés, à portée d'un geste. */
    private fun showSaved(q: String) {
        searchSeq++
        val rows = savedRows(q)
        results.rows = rows
        b.resultsInfo.isVisible = rows.isEmpty()
        b.resultsInfo.text = if (q.isEmpty()) "Tape une adresse, une ville, un lieu…" else "Continue de taper…"
        showResults()
    }

    private fun search(q: String) {
        if (q.length < 2) { showSaved(q); return }
        val seq = ++searchSeq
        val saved = savedRows(q)
        results.rows = saved
        b.resultsInfo.isVisible = true
        b.resultsInfo.text = "Recherche…"
        showResults()
        val center = map.center()
        val server = prefs.searchServer
        io.execute {
            val r = runCatching { Online.parseFound(Http.get(Online.searchUrl(server, q, center?.first, center?.second))) }
            main.post {
                if (seq != searchSeq || isFinishing) return@post
                val found = r.getOrNull()
                results.rows = saved + (found ?: emptyList()).map { Row(R.drawable.ic_place, it.name, it.detail, it) }
                b.resultsInfo.isVisible = found.isNullOrEmpty()
                b.resultsInfo.text = when {
                    found == null -> "Recherche impossible : vérifie ta connexion à Internet."
                    else -> "Aucun résultat pour « $q »."
                }
                showResults()
            }
        }
    }

    private fun showResults() {
        b.resultsCard.isVisible = true
        b.bottom.isVisible = false // la liste d'abord ; fiches et boutons reviennent ensuite
        // Au plus la moitié de l'écran : la carte reste visible.
        val maxH = resources.displayMetrics.heightPixels / 2
        b.results.layoutParams = b.results.layoutParams.apply {
            height = if (results.itemCount > 5) maxH else LinearLayout.LayoutParams.WRAP_CONTENT
        }
    }

    private fun closeSearch() {
        searchSeq++
        main.removeCallbacks(searchLater)
        b.resultsCard.isVisible = false
        b.bottom.isVisible = true
        b.search.clearFocus()
        hideKeyboard()
    }

    private fun pick(r: Row) {
        closeSearch()
        if (picking >= 0) {
            when (val t = r.tag) {
                is Stop -> withLocation { fill(t) }
                is Place -> fill(Stop(t.name, t.lat, t.lon))
                is Found -> fill(Stop(t.name, t.lat, t.lon))
            }
            return
        }
        when (val t = r.tag) {
            is Place -> select(placeSel(t))
            is Found -> select(Sel(t.name, t.detail, t.lat, t.lon))
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(b.search.windowToken, 0)
    }

    private fun showKeyboard() {
        getSystemService(InputMethodManager::class.java)?.showSoftInput(b.search, InputMethodManager.SHOW_IMPLICIT)
    }

    /** Adresse d'un point touché sur la carte (en ligne ; sinon les coordonnées restent). */
    private fun reverse(s: Sel) {
        val server = prefs.searchServer
        io.execute {
            val f = runCatching { Online.parseFound(Http.get(Online.reverseUrl(server, s.lat, s.lon))).firstOrNull() }.getOrNull() ?: return@execute
            main.post {
                if (sel != s) return@post
                val near = Geo.distance(s.lat, s.lon, f.lat, f.lon) < 150
                val named = s.copy(name = if (near) f.name else s.name, detail = listOf(f.detail.ifEmpty { f.name }, s.detail).joinToString("\n"))
                sel = named
                showSheet(named)
            }
        }
    }

    // ------------------------------------------------------------------ fiche d'un lieu

    private fun placeSel(p: Place) = Sel(p.name, ListActivity.label(p).let { if (p.kind == Place.PLACE) it else "${it} · ${Geo.coords(p.lat, p.lon)}" }, p.lat, p.lon, p)

    private fun setupSheets() {
        b.sheetClose.setOnClickListener { clearSelection() }
        b.sheetShare.setOnClickListener { sel?.let { share(it) } }
        b.sheetSave.setOnClickListener { sel?.let { if (it.place != null) editPlace(it.place) else savePlace(it) } }
        b.sheetRoute.setOnClickListener { sel?.let { routeTo(it) } }
        b.routeClose.setOnClickListener { closeRoute() }
        b.addStop.setOnClickListener { plan.addVia().takeIf { it >= 0 }?.let { renderStops(); startPick(it) } }
        b.reverseStops.setOnClickListener { cancelPick(); plan.reverse(); planChanged() }
        b.pickCancel.setOnClickListener { cancelPick() }
        val refit = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitStops() }
        listOf(b.top, b.bottom, b.stops).forEach { it.addOnLayoutChangeListener(refit) }
        b.routeSteps.setOnClickListener { showSteps() }
        b.routeGo.setOnClickListener { startGuide() }
        b.guideStop.setOnClickListener { stopGuide() }
        b.trackClose.setOnClickListener { closeTrack() }
        val ids = mapOf(Mode.FOOT to R.id.modeFoot, Mode.BIKE to R.id.modeBike, Mode.CAR to R.id.modeCar)
        b.modes.check(ids.getValue(prefs.mode))
        b.modes.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val mode = ids.entries.first { it.value == id }.key
            if (mode != prefs.mode) { prefs.mode = mode; computeRoute() }
        }
    }

    /** Fiche d'un lieu ; pendant un itinéraire, il reste affiché et la fiche propose d'y ajouter le lieu. */
    private fun select(s: Sel, move: Boolean = true) {
        closeTrack()
        cancelPick()
        b.routeCard.isVisible = false
        sel = s
        drawPin(s)
        showSheet(s)
        if (move) {
            map.moveTo(s.lat, s.lon, max(map.zoom(), 16.0))
        }
        following = false
        showLocateIcon()
    }

    private fun drawPin(s: Sel) = map.setPin(s.lat, s.lon)

    private fun showSheet(s: Sel) {
        b.sheet.isVisible = true
        b.sheetTitle.text = s.name
        val away = me?.let { " · à " + Geo.km(Geo.distance(it.latitude, it.longitude, s.lat, s.lon)) } ?: ""
        b.sheetDetail.text = s.detail + away
        b.sheetRoute.text = if (plan.active) "Ajouter à l'itinéraire" else "Itinéraire"
        b.sheetRoute.setIconResource(if (plan.active) R.drawable.ic_add else R.drawable.ic_route)
        b.sheetSave.setIconResource(if (s.place != null) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border)
        b.sheetSave.iconTint = android.content.res.ColorStateList.valueOf(
            if (s.place != null) accent else MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurface),
        )
    }

    private fun clearSelection() {
        sel = null
        b.sheet.isVisible = false
        map.setPin(null, null)
        if (plan.active) b.routeCard.isVisible = true
    }

    private fun share(s: Sel) {
        val text = (if (s.name == "Point sur la carte") "" else s.name + "\n") + Geo.shareUrl(s.lat, s.lon)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partager le lieu"))
    }

    private fun savePlace(s: Sel) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            setText(if (s.name == "Point sur la carte") "" else s.name)
            hint = "Nom du lieu"
            isSingleLine = true
            setSelectAllOnFocus(true)
        }
        val kinds = listOf(Place.PLACE to "Favori", Place.HOME to "Maison", Place.WORK to "Travail")
        val ids = kinds.map { View.generateViewId() }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            kinds.forEachIndexed { i, (_, label) -> addView(RadioButton(this@MainActivity).apply { id = ids[i]; text = label }) }
            check(ids[0])
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input); addView(group)
        }
        group.setOnCheckedChangeListener { _, id ->
            val k = kinds[ids.indexOf(id).coerceAtLeast(0)]
            if (k.first != Place.PLACE && (input.text.isBlank() || kinds.any { it.second == input.text.toString() })) input.setText(k.second)
        }
        MaterialAlertDialogBuilder(this).setTitle("Enregistrer le lieu").setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                val kind = kinds[ids.indexOf(group.checkedRadioButtonId).coerceAtLeast(0)].first
                val name = input.text.toString().trim().ifEmpty { kinds.first { it.first == kind }.second.takeIf { kind != Place.PLACE } ?: s.name }
                val id = db.save(Place(name = name, lat = s.lat, lon = s.lon, kind = kind))
                refreshPlaces()
                db.place(id)?.let { val ns = placeSel(it); sel = ns; showSheet(ns) }
                Toast.makeText(this, "Lieu enregistré", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null).show()
        input.requestFocus()
    }

    private fun editPlace(p: Place) {
        MaterialAlertDialogBuilder(this).setTitle(p.name)
            .setItems(arrayOf("Renommer…", "Supprimer des lieux enregistrés")) { _, i ->
                if (i == 0) {
                    val pad = (20 * resources.displayMetrics.density).toInt()
                    val input = EditText(this).apply { setText(p.name); isSingleLine = true; setSelectAllOnFocus(true) }
                    val box = android.widget.FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
                    MaterialAlertDialogBuilder(this).setTitle("Renommer").setView(box)
                        .setPositiveButton("OK") { _, _ ->
                            val n = input.text.toString().trim()
                            if (n.isNotEmpty()) { db.save(p.copy(name = n)); refreshPlaces(); db.place(p.id)?.let { val s = placeSel(it); sel = s; showSheet(s) } }
                        }
                        .setNegativeButton("Annuler", null).show()
                } else {
                    db.deletePlace(p.id)
                    refreshPlaces()
                    sel?.let { val s = it.copy(place = null, detail = Geo.coords(it.lat, it.lon)); sel = s; showSheet(s) }
                }
            }.show()
    }

    // ------------------------------------------------------------------ itinéraire

    /** Départ, étapes et arrivée. */
    private val plan = Plan()
    /** Point du plan en cours de choix (-1 : aucun). */
    private var picking = -1
    /** Le calcul attend de connaître la position. */
    private var waitingForMe = false
    private var routeSeq = 0

    /** « Itinéraire » sur une fiche : de ma position jusqu'au lieu ; plan en cours : le lieu y est ajouté. */
    private fun routeTo(s: Sel) {
        val stop = Stop(s.name, s.lat, s.lon)
        if (plan.active) {
            if (!plan.add(stop)) Toast.makeText(this, "Pas plus de ${Plan.MAX} points par itinéraire", Toast.LENGTH_SHORT).show()
        } else {
            plan.start(if (hasLocation()) Stop.mine() else null, stop)
        }
        clearSelection()
        openPlanner()
    }

    /** Menu « Itinéraire… » : départ de ma position, arrivée à choisir. */
    private fun newRoute() {
        closeTrack()
        sel?.let { clearSelection() }
        if (!plan.active) plan.start(if (hasLocation()) Stop.mine() else null, null)
        openPlanner()
    }

    private fun openPlanner() {
        b.sheet.isVisible = false
        b.routeCard.isVisible = true
        planChanged()
        plan.stops.indexOfFirst { it == null }.takeIf { it >= 0 }?.let { startPick(it) }
    }

    private fun planChanged() {
        renderStops()
        computeRoute()
    }

    /** Lignes du plan (pastille, nom, retrait) et leurs repères sur la carte. */
    private fun renderStops() {
        b.stops.removeAllViews()
        val onAccent = if (androidx.core.graphics.ColorUtils.calculateLuminance(accent) > 0.5) Color.BLACK else Color.WHITE
        val muted = ContextCompat.getColor(this, fr.suite.core.ui.R.color.muted)
        val text = ContextCompat.getColor(this, fr.suite.core.ui.R.color.on_bg)
        plan.stops.forEachIndexed { i, s ->
            val row = ItemStopBinding.inflate(layoutInflater, b.stops, false)
            row.badge.text = plan.label(i)
            row.badge.backgroundTintList = android.content.res.ColorStateList.valueOf(accent)
            row.badge.setTextColor(onAccent)
            row.name.text = s?.name ?: "Choisir ${plan.role(i)}"
            row.name.setTextColor(when { i == picking -> accent; s == null -> muted; else -> text })
            row.remove.isVisible = plan.size > 2
            row.remove.contentDescription = "Retirer ${plan.role(i)}"
            row.remove.setOnClickListener { cancelPick(); plan.remove(i); planChanged() }
            row.root.setOnClickListener { startPick(i) }
            row.root.setOnLongClickListener { stopMenu(i, it); true }
            b.stops.addView(row.root)
        }
        b.addStop.isVisible = plan.canAdd
        map.setStops(plan.stops.mapIndexedNotNull { i, s -> s?.takeIf { !it.mine }?.let { StopMark(it.lat, it.lon, plan.label(i)) } })
    }

    /**
     * Liste des points : toute sa hauteur si elle tient entre la barre du haut et les boutons ronds,
     * sinon elle défile (petits écrans, nombreuses étapes). Recalculée à chaque changement de mise en page.
     */
    private fun fitStops() {
        if (!b.routeCard.isVisible || !b.bottom.isVisible) return
        val rows = b.stops.height
        val others = b.bottom.height - b.stopsScroll.height
        val free = b.root.height - b.root.paddingTop - b.root.paddingBottom - b.top.height - others
        val minH = (44 * resources.displayMetrics.density).toInt()
        val target = if (rows <= free) LinearLayout.LayoutParams.WRAP_CONTENT else max(free, minH)
        if (b.stopsScroll.layoutParams.height != target) b.stopsScroll.post {
            b.stopsScroll.layoutParams = b.stopsScroll.layoutParams.apply { height = target }
        }
    }

    private fun stopMenu(i: Int, anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add("Changer").setOnMenuItemClickListener { startPick(i); true }
        if (i > 0) pm.menu.add("Monter").setOnMenuItemClickListener { cancelPick(); plan.move(i, -1); planChanged(); true }
        if (i < plan.size - 1) pm.menu.add("Descendre").setOnMenuItemClickListener { cancelPick(); plan.move(i, 1); planChanged(); true }
        if (plan.size > 2) pm.menu.add("Retirer").setOnMenuItemClickListener { cancelPick(); plan.remove(i); planChanged(); true }
        pm.show()
    }

    /** Mode « choix » : le prochain appui sur la carte ou résultat de recherche remplit le point [i]. */
    private fun startPick(i: Int) {
        if (i !in 0 until plan.size) return
        if (picking >= 0 && picking != i) cancelPick()
        picking = i
        b.pickCard.isVisible = true
        b.pickText.text = "Touche la carte ou cherche ${plan.role(i)}."
        b.search.hint = "Chercher ${plan.role(i)}"
        following = false
        showLocateIcon()
        renderStops()
    }

    private fun endPick() {
        picking = -1
        b.pickCard.isVisible = false
        b.search.hint = "Rechercher une adresse"
    }

    private fun cancelPick() {
        val i = picking
        if (i < 0) return
        endPick()
        if (b.resultsCard.isVisible) closeSearch()
        // Étape ajoutée puis abandonnée : on la retire.
        if (plan[i] == null && i in 1 until plan.size - 1) { plan.remove(i); planChanged() } else renderStops()
    }

    private fun fill(s: Stop) {
        val i = picking
        if (i < 0) return
        plan.set(i, s)
        endPick()
        closeSearch()
        b.search.setText("")
        planChanged()
        plan.stops.indexOfFirst { it == null }.takeIf { it >= 0 }?.let { startPick(it) }
    }

    private fun pickOnMap(lat: Double, lon: Double, placeId: Long?) {
        val p = placeId?.let { db.place(it) }
        if (p != null) { fill(Stop(p.name, p.lat, p.lon)); return }
        val s = Stop(Geo.coords(lat, lon), lat, lon)
        fill(s)
        reverseStop(s)
    }

    /** Nom d'un point touché sur la carte, trouvé en ligne (sinon ses coordonnées restent). */
    private fun reverseStop(s: Stop) {
        val server = prefs.searchServer
        io.execute {
            val f = runCatching { Online.parseFound(Http.get(Online.reverseUrl(server, s.lat, s.lon))).firstOrNull() }.getOrNull() ?: return@execute
            main.post {
                val i = plan.stops.indexOfFirst { it === s }
                if (i < 0 || isFinishing) return@post
                val near = Geo.distance(s.lat, s.lon, f.lat, f.lon) < 150
                plan.set(i, s.copy(name = if (near) f.name else "Près de ${f.name}"))
                renderStops()
            }
        }
    }

    private fun computeRoute() {
        if (!plan.active) return
        val seq = ++routeSeq
        waitingForMe = false
        val mode = prefs.mode
        b.routeSteps.isVisible = false
        b.routeGo.isVisible = false
        b.routeProgress.isVisible = false
        route = null
        map.setRoute(emptyList())
        val vias = plan.size - 2
        val detail = mode.label + if (vias > 0) " · $vias étape${if (vias > 1) "s" else ""}" else ""
        // Point manquant : sa ligne le dit déjà (« Choisir l'arrivée »).
        b.routeSummary.isVisible = plan.complete
        b.routeDetail.isVisible = plan.complete
        if (!plan.complete) return
        val points = plan.points(me?.let { it.latitude to it.longitude })
        if (points == null) {
            b.routeSummary.text = "Position inconnue"
            b.routeDetail.text = "Recherche de ta position… Dehors, c'est plus rapide."
            waitingForMe = true
            startLocation()
            return
        }
        b.routeSummary.text = mode.label
        b.routeDetail.text = "Calcul de l'itinéraire…"
        b.routeProgress.isVisible = true
        requestRoute(mode, points) { r ->
            if (seq != routeSeq) return@requestRoute
            b.routeProgress.isVisible = false
            val res = r.getOrNull()
            if (res == null) {
                b.routeSummary.text = "Pas d'itinéraire"
                b.routeDetail.text = if (r.isFailure) (r.exceptionOrNull() as? Http.Failure)?.message ?: "Calcul impossible : vérifie ta connexion à Internet."
                else "Aucun chemin trouvé ${mode.label.lowercase()} entre ces points."
                return@requestRoute
            }
            route = res
            drawRoute(res)
            b.routeSummary.text = Online.summary(res)
            b.routeDetail.text = detail
            b.routeSteps.isVisible = res.steps.isNotEmpty()
            b.routeGo.isVisible = true
            if (resumeGuide) { resumeGuide = false; startGuide() } else fit(res.line)
        }
    }

    /** Itinéraire passant par [points] (lat, lon) ; [done] sur le fil principal. */
    private fun requestRoute(mode: Mode, points: List<Pair<Double, Double>>, done: (Result<Route?>) -> Unit) {
        val server = prefs.routeServer
        io.execute {
            val r = runCatching { Online.parseRoute(Http.get(Online.routeUrl(server, mode, points)), mode) }
            // Type d'erreur seulement : le message peut contenir l'adresse, donc les points.
            r.exceptionOrNull()?.let { e -> android.util.Log.w("Carte", "Itinéraire impossible : ${e.javaClass.name} / ${e.cause?.javaClass?.name}") }
            main.post { if (!isFinishing) done(r) }
        }
    }

    private fun drawRoute(r: Route) = map.setRoute(r.line)

    private fun closeRoute() {
        if (guiding) { plan.clear(); stopGuide() }
        routeSeq++
        waitingForMe = false
        if (picking >= 0) { endPick(); if (b.resultsCard.isVisible) closeSearch() }
        plan.clear()
        route = null
        map.setRoute(emptyList())
        map.setStops(emptyList())
        b.routeCard.isVisible = false
        sel?.let { showSheet(it) }
    }

    // ------------------------------------------------------------------ guidage

    private var guiding = false
    private var guide: Guide? = null
    private var guideMode = Mode.FOOT
    /** Points encore à atteindre, dans l'ordre (le guidage part toujours de la position). */
    private var guideTargets: List<Stop> = emptyList()
    private var guideLegsDone = 0
    private var offCount = 0
    private var lastReroute = 0L
    private var rerouting = false
    /** Écran recréé pendant un guidage : il reprend dès que l'itinéraire est recalculé. */
    private var resumeGuide = false

    /** « Démarrer » : guidage depuis la position jusqu'à l'arrivée, en passant par les étapes. */
    private fun startGuide() = withLocation {
        val r = route ?: return@withLocation
        val stops = plan.stops.filterNotNull()
        if (stops.size < 2) return@withLocation
        cancelPick()
        if (b.resultsCard.isVisible) closeSearch()
        guiding = true
        guideMode = r.mode
        // Départ ailleurs qu'à ma position : on y va d'abord, comme une étape.
        guideTargets = if (stops[0].mine) stops.drop(1) else stops
        guideLegsDone = 0
        offCount = 0
        rerouting = false
        lastReroute = 0L
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b.searchCard.isVisible = false
        b.guideCard.isVisible = true
        b.routeCard.isVisible = false
        b.sheet.isVisible = false
        b.guideBar.isVisible = true
        b.guideDist.text = ""
        b.guideText.text = "C'est parti"
        b.guideRemain.text = Online.summary(r)
        b.guideEta.text = ""
        if (stops[0].mine) setGuideRoute(r) else guide = null
        following = true
        showLocateIcon()
        startLocation()
        me?.let { map.moveTo(it.latitude, it.longitude, max(map.zoom(), 17.0)) }
        guideUpdate()
    }

    private fun stopGuide() {
        if (!guiding) return
        guiding = false
        guide = null
        rerouting = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b.guideCard.isVisible = false
        b.guideBar.isVisible = false
        b.searchCard.isVisible = true
        if (plan.active) { b.routeCard.isVisible = true; planChanged() }
    }

    private fun setGuideRoute(r: Route) {
        route = r
        guide = Guide(r)
        guideLegsDone = 0
        offCount = 0
        drawRoute(r)
    }

    private fun guideNote(text: String?) {
        b.guideNote.text = text
        b.guideNote.isVisible = text != null
    }

    /** À chaque position : consigne suivante, reste à parcourir, écart au tracé. */
    private fun guideUpdate() {
        if (!guiding) return
        val l = me ?: run { guideNote("Recherche de ta position… Dehors, c'est plus rapide."); return }
        val g = guide ?: run { reroute(); return }
        val st = g.update(l.latitude, l.longitude)
        if (st.legsDone > guideLegsDone) {
            Toast.makeText(this, if (st.legsDone - guideLegsDone > 1) "Étapes atteintes" else "Étape atteinte", Toast.LENGTH_SHORT).show()
            guideLegsDone = st.legsDone
        }
        if (st.arrived) {
            b.guideDist.text = "Tu es arrivé"
            b.guideText.text = guideTargets.lastOrNull()?.name ?: ""
            b.guideRemain.text = "Arrivée"
            b.guideEta.text = ""
            b.guideStop.text = "Terminer"
            guideNote(null)
            return
        }
        b.guideStop.text = "Arrêter"
        b.guideDist.text = Guide.distance(st.toNext)
        b.guideText.text = st.next?.text ?: "Continue jusqu'à l'arrivée"
        b.guideRemain.text = "${Online.minutes(st.remainingSeconds)} · ${Geo.km(st.remaining)}"
        b.guideEta.text = "Arrivée vers " + android.text.format.DateFormat.getTimeFormat(this)
            .format(java.util.Date(System.currentTimeMillis() + (st.remainingSeconds * 1000).toLong()))
        // Hors du tracé plusieurs fois de suite (un point GPS isolé peut sauter) : nouvel itinéraire.
        val accuracy = if (l.hasAccuracy()) l.accuracy else 30f
        offCount = if (Guide.isOff(st.off, accuracy, guideMode)) offCount + 1 else 0
        if (offCount >= 3) reroute() else if (!rerouting) guideNote(null)
    }

    /** Nouvel itinéraire depuis la position, vers les points pas encore atteints. */
    private fun reroute() {
        val l = me ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (rerouting || now - lastReroute < 10_000) return
        rerouting = true
        lastReroute = now
        guideNote("Nouvel itinéraire…")
        val targets = guideTargets.drop(guideLegsDone)
        val here = l.latitude to l.longitude
        val points = listOf(here) + targets.map { if (it.mine) here else it.lat to it.lon }
        requestRoute(guideMode, points) { r ->
            rerouting = false
            if (!guiding) return@requestRoute
            val res = r.getOrNull()
            if (res == null) { guideNote("Pas de nouvel itinéraire pour l'instant (réseau ?). Nouvel essai bientôt."); return@requestRoute }
            guideTargets = targets
            setGuideRoute(res)
            guideNote(null)
            guideUpdate()
        }
    }

    private fun showSteps() {
        val r = route ?: return
        val items = r.steps.map { s ->
            if (s.distance >= 1 && !s.text.startsWith("Tu es arrivé")) "${s.text}\npuis ${Geo.km(s.distance)}" else s.text
        }.toTypedArray<CharSequence>()
        MaterialAlertDialogBuilder(this).setTitle(Online.summary(r))
            .setItems(items) { _, i ->
                val s = r.steps[i]
                map.moveTo(s.lat, s.lon, 18.0)
            }
            .setPositiveButton("Fermer", null).show()
    }

    // ------------------------------------------------------------------ trajets

    private val recordingChanged: () -> Unit = {
        val on = Recording.active
        b.recCard.isVisible = on
        b.record.isVisible = !on
        if (on) {
            val s = Recording.stats
            b.recState.text = if (Recording.paused) "Trajet en pause" else "Trajet en cours"
            b.recStats.text = listOfNotNull(Geo.km(s.distance), Geo.duration(s.movingMs), if (s.gain >= 1) "+${s.gain.toInt()} m" else null).joinToString(" · ")
            b.recPause.setIconResource(if (Recording.paused) R.drawable.ic_play else R.drawable.ic_pause)
            b.recPause.contentDescription = if (Recording.paused) "Reprendre" else "Pause"
        }
        if (::map.isInitialized) map.setRecording(if (on) Recording.points.map { doubleArrayOf(it.lon, it.lat) } else emptyList())
    }

    private fun startRecording() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Pour enregistrer un trajet, autorise la position précise.", Toast.LENGTH_LONG).show()
            return
        }
        TrackService.start(this)
        Toast.makeText(this, "Enregistrement du trajet commencé", Toast.LENGTH_SHORT).show()
        following = true
        locate()
    }

    private fun confirmStop() {
        MaterialAlertDialogBuilder(this).setTitle("Terminer le trajet ?")
            .setMessage(b.recStats.text)
            .setPositiveButton("Terminer") { _, _ ->
                val id = Recording.trackId
                TrackService.send(this, TrackService.ACTION_STOP)
                main.postDelayed({
                    if (db.track(id) != null) showTrack(id) else Toast.makeText(this, "Trajet trop court : rien n'est gardé.", Toast.LENGTH_SHORT).show()
                }, 400)
            }
            .setNegativeButton("Continuer", null).show()
    }

    private fun showTrack(id: Long) {
        val t = db.track(id) ?: return
        clearSelection()
        closeRoute()
        shownTrack = id
        val pts = db.points(id).map { doubleArrayOf(it.lon, it.lat) }
        map.setTrack(pts)
        b.trackCard.isVisible = true
        b.trackTitle.text = t.name
        b.trackStats.text = listOfNotNull(Geo.km(t.distance), Geo.duration(t.movingMs), if (t.gain >= 1) "+${t.gain.toInt()} m" else null).joinToString(" · ")
        map.ready { fit(pts) }
    }

    private fun closeTrack() {
        shownTrack = 0
        map.setTrack(emptyList())
        b.trackCard.isVisible = false
    }

    // ------------------------------------------------------------------ menu

    private fun showMenu() {
        val pm = PopupMenu(this, b.menu)
        pm.menu.add(0, 8, 0, "Itinéraire…")
        pm.menu.add(0, 1, 0, "Lieux enregistrés")
        pm.menu.add(0, 2, 1, "Trajets")
        pm.menu.add(0, 3, 2, "Zones hors ligne")
        pm.menu.add(0, 4, 3, "Télécharger cette zone…")
        pm.menu.add(0, 7, 4, "Carte vectorielle").apply { isCheckable = true; isChecked = prefs.vectorMap }
        pm.menu.add(0, 5, 5, "Serveurs…")
        pm.menu.add(0, 6, 6, "À propos")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> startActivity(ListActivity.intent(this, ListActivity.PLACES))
                2 -> startActivity(ListActivity.intent(this, ListActivity.TRACKS))
                3 -> startActivity(ListActivity.intent(this, ListActivity.ZONES))
                4 -> downloadZone()
                5 -> servers()
                6 -> about()
                7 -> switchMap()
                8 -> newRoute()
            }
            true
        }
        pm.show()
    }

    private fun downloadZone() {
        val bb = map.bounds() ?: return
        val vector = prefs.vectorMap
        val tiles = Zones.count(bb[0], bb[1], bb[2], bb[3], vector)
        if (Zones.tooBig(tiles, vector)) {
            MaterialAlertDialogBuilder(this).setTitle("Zone trop grande")
                .setMessage("Rapproche-toi (une ville, un département) puis réessaie.")
                .setPositiveButton("OK", null).show()
            return
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply { hint = "Nom de la zone"; isSingleLine = true }
        val note = TextView(this).apply {
            text = "Environ ${android.text.format.Formatter.formatShortFileSize(this@MainActivity, Zones.estimateBytes(tiles, vector))}. " +
                "La zone affichée sera visible sans Internet (carte ${if (vector) "vectorielle" else "classique"}), " +
                "aussi dans les autres apps de la suite. Garde l'app ouverte ou reviens-y pour finir le téléchargement."
            setPadding(0, pad / 2, 0, 0)
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0); addView(input); addView(note) }
        MaterialAlertDialogBuilder(this).setTitle("Télécharger cette zone").setView(box)
            .setPositiveButton("Télécharger") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Zone du " + android.text.format.DateFormat.getDateFormat(this).format(java.util.Date()) }
                Zones.add(name, bb[0], bb[1], bb[2], bb[3], vector, resources.displayMetrics.density)
                main.postDelayed({ startActivity(ListActivity.intent(this, ListActivity.ZONES)) }, 300)
            }
            .setNegativeButton("Annuler", null).show()
        input.requestFocus()
    }

    /** Bascule vectorielle ⇄ classique : l'écran est recréé avec l'autre moteur. */
    private fun switchMap() {
        val vector = !prefs.vectorMap
        if (vector && !fr.suite.core.map.MapMode.vectorByDefault(this)) {
            MaterialAlertDialogBuilder(this).setTitle("Carte vectorielle")
                .setMessage("Plus fine, mais lourde : sur ce téléphone elle risque d'être lente ou de fermer l'app. La carte classique reste disponible dans ce menu.")
                .setPositiveButton("Essayer") { _, _ -> prefs.vectorMap = true; recreate() }
                .setNegativeButton("Annuler", null).show()
            return
        }
        prefs.vectorMap = vector
        recreate()
    }

    private fun servers() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        fun field(label: String, value: String) = EditText(this).apply { hint = label; setText(value); isSingleLine = true }
        val search = field("Recherche (Photon)", prefs.searchServer)
        val routing = field("Itinéraires (OSRM)", prefs.routeServer)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0)
            addView(TextView(this@MainActivity).apply { text = "Recherche d'adresses (Photon)" }); addView(search)
            addView(TextView(this@MainActivity).apply { text = "Itinéraires (OSRM)"; setPadding(0, pad / 2, 0, 0) }); addView(routing)
        }
        MaterialAlertDialogBuilder(this).setTitle("Serveurs").setView(box)
            .setPositiveButton("Enregistrer") { _, _ -> prefs.searchServer = search.text.toString(); prefs.routeServer = routing.text.toString() }
            .setNeutralButton("Par défaut") { _, _ -> prefs.searchServer = ""; prefs.routeServer = "" }
            .setNegativeButton("Annuler", null).show()
    }

    private fun about() {
        MaterialAlertDialogBuilder(this).setTitle("Carte")
            .setMessage(
                "Données cartographiques © les contributeurs d'OpenStreetMap (licence ODbL).\n\n" +
                    "Fond de carte : OpenFreeMap (OpenMapTiles).\n" +
                    "Recherche d'adresses : Photon (Komoot).\n" +
                    "Itinéraires : OSRM, serveur FOSSGIS (routing.openstreetmap.de).\n\n" +
                    "Ni compte ni publicité. Tes lieux et tes trajets restent sur le téléphone ; seules les recherches " +
                    "et les itinéraires que tu demandes sont envoyés à ces services, sans rien qui t'identifie.",
            )
            .setPositiveButton("OK", null).show()
    }

    // ------------------------------------------------------------------ liens reçus

    private var intentHandled = false

    private fun handle(i: Intent?) {
        i ?: return
        val place = i.getLongExtra(EXTRA_PLACE, 0)
        val track = i.getLongExtra(EXTRA_TRACK, 0)
        when {
            place != 0L -> { intentHandled = true; db.place(place)?.let { p -> map.ready { select(placeSel(p)) } } }
            track != 0L -> { intentHandled = true; showTrack(track) }
            i.action == Intent.ACTION_VIEW && i.data != null -> {
                val t = Geo.parseLink(i.data.toString()) ?: return
                intentHandled = true
                val lat = t.lat; val lon = t.lon
                if (lat != null && lon != null) {
                    map.ready {
                        select(Sel(t.label ?: t.query ?: "Lieu partagé", Geo.coords(lat, lon), lat, lon), move = false)
                        map.moveTo(lat, lon, t.zoom ?: 16.0, animate = false)
                    }
                } else if (t.query != null) {
                    b.search.requestFocus()
                    b.search.setText(t.query)
                    b.search.setSelection(b.search.text.length)
                    main.removeCallbacks(searchLater)
                    search(t.query)
                }
            }
        }
        // Une fois traité, l'intent n'est pas rejoué (rotation, retour).
        setIntent(Intent(this, MainActivity::class.java))
    }

    companion object {
        private val LOCATION_PERMS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        private const val EXTRA_PLACE = "place"
        private const val EXTRA_TRACK = "track"
        private const val STATE_PLAN = "plan"
        private const val STATE_GUIDING = "guiding"

        fun showPlace(ctx: Context, id: Long) = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_PLACE, id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun showTrack(ctx: Context, id: Long) = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_TRACK, id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
