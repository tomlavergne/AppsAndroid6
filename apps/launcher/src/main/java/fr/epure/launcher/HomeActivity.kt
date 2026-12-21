package fr.epure.launcher

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.HapticFeedbackConstants
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import android.provider.Settings
import fr.suite.core.ui.Accent
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.ThemeMode
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import fr.epure.launcher.data.AppEntry
import fr.epure.launcher.data.AppRepository
import fr.epure.launcher.data.AppSearch
import fr.epure.launcher.data.Folder
import fr.epure.launcher.data.LauncherState
import fr.epure.launcher.data.Prefs
import fr.epure.launcher.databinding.ActivityHomeBinding
import fr.epure.launcher.ui.AppAdapter
import fr.epure.launcher.ui.AppMenu
import fr.epure.launcher.ui.DragController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import kotlin.math.abs

class HomeActivity : AppCompatActivity() {

    private lateinit var b: ActivityHomeBinding
    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var launcherApps: LauncherApps
    private lateinit var drawerAdapter: AppAdapter
    private lateinit var gestures: GestureDetector
    private lateinit var menu: AppMenu
    private lateinit var drag: DragController

    lateinit var state: LauncherState
        private set
    var apps: List<AppEntry> = emptyList()
        private set

    private var byKey: Map<String, AppEntry> = emptyMap()
    private var loadJob: Job? = null
    private var drawerOpen = false

    /** Page affichée de l'accueil, et nombre de pages. */
    var page = 0
        private set
    var pages = 1
        private set

    /** Vrai pendant un glisser : une page vide de plus au bout, et pas de tassement des pages. */
    var dragging = false
    private val collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

    /** Menu ouvert (app ou launcher), pour le fermer quand un glisser commence. */
    var popup: PopupMenu? = null

    // ------------------------------------------------------------------ cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        // Toujours sombre, mais avec la couleur d'accent de la suite (réglée dans l'app Réglages).
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        appliedAccent = SuiteTheme.accent(this)
        theme.applyStyle(Accent.of(appliedAccent).style, true)
        super.onCreate(null) // stateNotNeeded : rien à restaurer
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(b.root)

        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.home.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            b.drawer.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            b.dropBar.setPadding(b.dropBar.paddingLeft, bars.top + (8 * resources.displayMetrics.density).toInt(), b.dropBar.paddingRight, 0)
            insets
        }

        prefs = Prefs(this)
        state = prefs.load()
        applyBackground()
        repo = AppRepository(this)
        launcherApps = getSystemService(LauncherApps::class.java)
        menu = AppMenu(this)

        drag = DragController(this, b).also { it.attach() }
        setupHome()
        setupDrawer()
        setupFolderPanel()
        setupSearch()
        setupGestures()

        onBackPressedDispatcher.addCallback(this) {
            if (openFolderId != null) closeFolder() else if (drawerOpen) closeDrawer() else goToPage(0)
        }
        launcherApps.registerCallback(packageCallback, Handler(Looper.getMainLooper()))
        reload()
    }

    override fun onDestroy() {
        launcherApps.unregisterCallback(packageCallback)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ thème des apps

    private val toggleTheme get() = Intent(TOGGLE_THEME).setPackage(AppRepository.SUITE_SETTINGS)

    /** Réglages (récent) sait basculer le thème de la suite. Épure, lui, reste toujours sombre. */
    // Android 6 : null (et non une liste vide) quand Réglages est absent, d'où le type nullable.
    fun canToggleTheme() = runCatching {
        val found: List<android.content.pm.ResolveInfo>? = packageManager.queryBroadcastReceivers(toggleTheme, 0)
        !found.isNullOrEmpty()
    }.getOrDefault(false)

    /** Les apps de la suite sont-elles en sombre ? (« Selon le système » : sombre seulement sur Android 10+ réglé en sombre.) */
    fun appsDark() = when (SuiteTheme.themeMode(this)) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> Build.VERSION.SDK_INT >= 29 &&
            (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun toggleAppsTheme() {
        val dark = !appsDark()
        sendBroadcast(toggleTheme.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        Toast.makeText(this, if (dark) "Apps en mode sombre" else "Apps en mode clair", Toast.LENGTH_SHORT).show()
    }

    /** Couleur de la suite appliquée à la création ; changée dans Réglages, l'accueil est recréé. */
    private var appliedAccent = ""

    override fun onStart() {
        super.onStart()
        if (SuiteTheme.accent(this) != appliedAccent) { recreate(); return }
        // Les préférences font foi : relues à chaque retour, au cas où une autre instance les aurait changées.
        if (apps.isNotEmpty()) {
            state = prefs.load()
            render()
        }
    }

    override fun onStop() {
        super.onStop()
        popup?.dismiss()
        closeFolder(animate = false)
        // En revenant d'une app ouverte depuis le tiroir, on retrouve l'accueil.
        if (drawerOpen) closeDrawer(animate = false)
    }

    /** Bouton Accueil pressé alors qu'on est déjà sur le launcher. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        popup?.dismiss()
        if (openFolderId != null) closeFolder()
        else if (drawerOpen) closeDrawer()
        else goToPage(0)
    }

    // ------------------------------------------------------------------ données

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            state.forgetPackage(packageName)
            save()
            reload()
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    /** Taille en pixels des icônes actuellement chargées. */
    private var loadedPx: Int? = null

    private fun iconPx() = dp(state.iconDp)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun reload() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val first = !state.initialized
            val px = iconPx()
            val (list, defaults) = withContext(Dispatchers.Default) {
                val l = repo.loadAll(px)
                l to (if (first) repo.defaultApps(l) else null)
            }
            apps = list
            byKey = list.associateBy { it.key }
            // App de la suite installée (Réglages, Photo) : elle prend la place de l'app d'origine sur l'accueil.
            for ((suite, originals) in AppRepository.REPLACES) {
                val app = list.firstOrNull { it.pkg == suite } ?: continue
                var changed = false
                for (pkg in originals) changed = state.replacePackage(pkg, app.key) || changed
                if (changed) save()
            }
            loadedPx = px
            folderIcons.clear()
            if (defaults != null) {
                // Posées par render() dès que la grille est mesurée.
                state.pending.addAll(defaults)
                state.initialized = true
                save()
            }
            render()
        }
    }

    fun save() = prefs.save(state)

    fun labelOf(app: AppEntry) = state.labelFor(app.key, app.originalLabel)

    /** Cases d'une page (0 tant que la grille n'est pas mesurée). */
    val perPage get() = b.grid.cellCount

    /** Cases utilisables : toutes les pages, plus une page vide pour ce qui arrive. */
    val homeCapacity get() = perPage * (pages + 1)

    /** Apps du tiroir (non masquées), par ordre alphabétique. */
    private fun drawerApps() =
        apps.filter { it.key !in state.hidden }.sortedWith { x, y -> collator.compare(labelOf(x), labelOf(y)) }

    /** Dernier fond appliqué (null = fond d'écran Android), pour ne toucher la fenêtre qu'en cas de changement. */
    private var appliedBackground: Int? = UNSET

    /**
     * Couleur unie : la fenêtre cesse de composer le fond d'écran Android (moins de mémoire et de GPU).
     * Sinon, fond d'écran Android sous un voile sombre.
     */
    private fun applyBackground() {
        val color = state.backgroundColor
        val previous = appliedBackground
        if (color == previous) return
        if (color == null && previous != UNSET) {
            // Android 6 ne réaffiche pas le fond d'écran si on remet le drapeau à chaud :
            // on recrée l'écran, qui repart du thème (fond d'écran visible).
            recreate()
            return
        }
        appliedBackground = color
        if (color != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(color))
            b.root.background = null
            b.bottomScrim.isVisible = false
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            b.root.setBackgroundResource(R.color.veil)
            b.bottomScrim.isVisible = true
        }
    }

    /**
     * Redessine accueil et tiroir à partir de [state] et de la liste des apps. L'accueil ne garde que
     * les apps qu'on y pose ; le tiroir les a toutes. Les pages s'ajoutent quand l'accueil déborde.
     */
    fun render() {
        applyBackground()
        applyDisplaySettings()
        b.grid.columns = state.columns
        (b.drawerList.layoutManager as GridLayoutManager).spanCount = state.columns

        val per = perPage
        if (per > 0) {
            var changed = false
            if (apps.isNotEmpty()) {
                changed = purgeGone()
                changed = state.flushPending(per * state.pageCount(per, state.pending.size)) || changed
            }
            if (!dragging) changed = state.compactPages(per) || changed
            if (changed) save()
            pages = state.pageCount(per) + if (dragging) 1 else 0
            page = page.coerceIn(0, pages - 1)
        }
        val offset = page * per
        b.grid.cells.forEachIndexed { i, cell ->
            val v = cell.root
            val value = state.home[offset + i]
            val folderId = LauncherState.folderIdOf(value)
            val folder = folderId?.let { state.folders[it] }
            val app = value?.let { byKey[it] }
            v.tag = folder ?: app
            if (folderId != null && folder != null) {
                val icon = folderIcon(folder)
                cell.icon.setImageBitmap(icon)
                cell.label.text = folder.name
                v.contentDescription = folder.name
                v.visibility = View.VISIBLE
                v.setOnClickListener { openFolder(folderId) }
                v.setOnLongClickListener { drag.startFolder(folderId, icon, v); true }
            } else if (app != null) {
                cell.icon.setImageBitmap(app.icon)
                cell.label.text = labelOf(app)
                v.contentDescription = labelOf(app)
                v.visibility = View.VISIBLE
                v.setOnClickListener { launch(app, cell.icon) }
                v.setOnLongClickListener { drag.start(app, v, AppMenu.Where.HOME); true }
            } else {
                // Case vide : invisible, mais garde sa place (et ne capte pas le toucher).
                v.visibility = View.INVISIBLE
                v.setOnClickListener(null)
                v.setOnLongClickListener(null)
            }
        }
        showDots()
        b.emptyHint.isVisible = state.home.isEmpty() && apps.isNotEmpty()

        // Dossier ouvert : contenu à jour, ou fermeture s'il a disparu (dissous, supprimé).
        openFolderId?.let { id ->
            val f = state.folders[id]
            if (f == null) closeFolder(animate = false) else fillFolder(id, f)
        }

        refreshDrawer()
    }

    /**
     * Oublie les apps posées qui ont disparu sans prévenir (masquées par l'administrateur, désactivées,
     * désinstallées pendant que le lanceur ne tournait pas), ou dont l'activité a changé de nom :
     * leurs cases redeviennent libres. Une app en cours de mise à jour reste installée, donc gardée.
     */
    private fun purgeGone(): Boolean {
        val placed = state.home.values.filter { LauncherState.folderIdOf(it) == null } + state.folders.values.flatMap { it.apps }
        val pkgsShown = apps.mapTo(HashSet()) { it.pkg }
        val gone = placed.filter { key ->
            if (key in byKey) return@filter false
            val pkg = key.substringBefore('/')
            pkg in pkgsShown || !installedAndEnabled(pkg)
        }
        gone.forEach { state.forgetKey(it) }
        return gone.isNotEmpty()
    }

    private fun installedAndEnabled(pkg: String): Boolean = try {
        packageManager.getApplicationInfo(pkg, 0).enabled
    } catch (_: Exception) {
        false
    }

    // ------------------------------------------------------------------ pages

    /** Points de pages en bas de l'écran (seulement s'il y en a plusieurs). */
    private fun showDots() {
        val dots = b.pageDots
        dots.isVisible = pages > 1
        if (pages <= 1) return
        if (dots.childCount != pages) {
            dots.removeAllViews()
            val size = dp(6)
            repeat(pages) {
                dots.addView(View(this).apply { setBackgroundResource(R.drawable.bg_dot) },
                    android.widget.LinearLayout.LayoutParams(size, size).apply { setMargins(dp(4), 0, dp(4), 0) })
            }
        }
        for (i in 0 until dots.childCount) dots.getChildAt(i).alpha = if (i == page) 1f else 0.35f
    }

    /** Passe à la page [target], en glissant dans le sens du geste. */
    fun goToPage(target: Int, animate: Boolean = true) {
        val t = target.coerceIn(0, pages - 1)
        if (t == page) return
        val dir = if (t > page) 1f else -1f
        page = t
        val g = b.grid
        g.animate().cancel()
        if (!animate || g.width == 0) {
            g.translationX = 0f
            g.alpha = 1f
            render()
            return
        }
        val shift = g.width * 0.25f
        g.animate().translationX(-dir * shift).alpha(0f).setDuration(100).withEndAction {
            render()
            g.translationX = dir * shift
            g.animate().translationX(0f).alpha(1f).setDuration(170).setInterpolator(DecelerateInterpolator()).withEndAction(null).start()
        }.start()
    }

    // ------------------------------------------------------------------ vues

    private fun setupHome() {
        b.grid.columns = state.columns
        b.grid.onCellsChanged = { if (apps.isNotEmpty()) render() }
    }

    // ------------------------------------------------------------------ dossiers

    /** Dossier affiché, ou null. */
    var openFolderId: String? = null
        private set

    private lateinit var folderAdapter: AppAdapter

    private fun setupFolderPanel() {
        folderAdapter = AppAdapter(::labelOf, ::launch) { app, v -> drag.start(app, v, AppMenu.Where.FOLDER) }
        b.folderList.layoutManager = GridLayoutManager(this, 4)
        b.folderList.adapter = folderAdapter
        b.folderPanel.setOnClickListener { closeFolder() }
        b.folderTitle.setOnClickListener { openFolderId?.let(menu::renameFolder) }
    }

    fun openFolder(id: String) {
        val folder = state.folders[id] ?: return
        popup?.dismiss()
        openFolderId = id
        fillFolder(id, folder)
        val p = b.folderPanel
        p.animate().cancel()
        p.alpha = 0f
        p.isVisible = true
        b.folderCard.scaleX = 0.92f
        b.folderCard.scaleY = 0.92f
        p.animate().alpha(1f).setDuration(150).start()
        b.folderCard.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun fillFolder(id: String, folder: Folder) {
        b.folderTitle.text = folder.name
        (b.folderList.layoutManager as GridLayoutManager).spanCount = folder.apps.size.coerceIn(2, 4)
        folderAdapter.submit(folder.apps.mapNotNull { byKey[it] })
    }

    fun closeFolder(animate: Boolean = true) {
        if (openFolderId == null) return
        openFolderId = null
        val p = b.folderPanel
        p.animate().cancel()
        if (animate) p.animate().alpha(0f).setDuration(120).withEndAction { p.isVisible = false }.start()
        else p.isVisible = false
    }

    fun showFolderMenu(id: String, anchor: View) = menu.showForFolder(id, anchor)

    /** Icône d'un dossier : ses quatre premières apps en miniature sur un carré arrondi translucide. */
    private val folderIcons = HashMap<String, Bitmap>()

    private fun folderIcon(folder: Folder): Bitmap {
        val shown = folder.apps.mapNotNull { byKey[it] }.take(4)
        val size = shown.firstOrNull()?.icon?.width ?: iconPx()
        val signature = size.toString() + "|" + shown.joinToString("|") { it.key }
        folderIcons[signature]?.let { return it }
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.26f, size * 0.26f, bg)
        val pad = size * 0.12f
        val gap = size * 0.06f
        val mini = (size - 2 * pad - gap) / 2
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val dst = RectF()
        shown.forEachIndexed { i, app ->
            val x = pad + (i % 2) * (mini + gap)
            val y = pad + (i / 2) * (mini + gap)
            dst.set(x, y, x + mini, y + mini)
            c.drawBitmap(app.icon, null, dst, paint)
        }
        if (folderIcons.size > 32) folderIcons.clear()
        folderIcons[signature] = bmp
        return bmp
    }

    /**
     * Grandes icônes / noms : appliqués à la grille et aux dossiers. Les bitmaps
     * sont redessinés à la nouvelle taille (rechargement) pour rester nets.
     */
    private fun applyDisplaySettings() {
        val large = state.iconDp > 48
        b.grid.iconDp = state.iconDp
        b.grid.showLabels = state.showLabels
        val px = iconPx()
        for (a in listOf(drawerAdapter, folderAdapter)) {
            if (a.iconPx != px) {
                a.iconPx = px
                a.largeText = large
            }
        }
        if (loadedPx != null && loadedPx != px) {
            loadedPx = px
            reload()
        }
    }

    // ------------------------------------------------------------------ tiroir et recherche

    private val searchQuery get() = b.drawerSearch.text?.toString().orEmpty()

    /** Liste du tiroir : apps non masquées, triées par nom, filtrées par la recherche. */
    private fun refreshDrawer() {
        val shown = AppSearch.filter(drawerApps(), searchQuery, ::labelOf)
        drawerAdapter.submit(shown)
        b.searchEmpty.isVisible = shown.isEmpty() && searchQuery.isNotBlank()
        b.searchClear.isVisible = searchQuery.isNotEmpty()
    }

    private fun clearSearch() {
        if (searchQuery.isNotEmpty()) b.drawerSearch.text = null
        b.drawerSearch.clearFocus()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(b.drawerSearch.windowToken, 0)
    }

    private fun setupSearch() {
        b.drawerSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                refreshDrawer()
                b.drawerList.scrollToPosition(0)
            }
        })
        b.drawerSearch.setOnEditorActionListener { v, actionId, event ->
            // Bouton « Aller » du clavier, ou touche Entrée d'un clavier physique.
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId != EditorInfo.IME_ACTION_GO && !enter) return@setOnEditorActionListener false
            val first = drawerAdapter.items.firstOrNull()
            if (first != null && searchQuery.isNotBlank()) launch(first, v)
            true
        }
        b.searchClear.setOnClickListener { b.drawerSearch.text = null }
        // Faire défiler la liste range le clavier.
        b.drawerList.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: androidx.recyclerview.widget.RecyclerView, newState: Int) {
                if (newState == androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_DRAGGING && b.drawerSearch.hasFocus()) {
                    b.drawerSearch.clearFocus()
                    getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(b.drawerSearch.windowToken, 0)
                }
            }
        })
    }

    private fun setupDrawer() {
        drawerAdapter = AppAdapter(::labelOf, ::launch) { app, v -> drag.start(app, v, AppMenu.Where.DRAWER) }
        b.drawerList.layoutManager = GridLayoutManager(this, state.columns)
        b.drawerList.adapter = drawerAdapter
        b.drawerList.setHasFixedSize(true)
        b.drawerList.setItemViewCacheSize(24)
    }

    // ------------------------------------------------------------------ gestes

    private fun setupGestures() {
        val density = resources.displayMetrics.density
        val minDistance = 56 * density
        val minVelocity = 500 * density
        val notificationDistance = 32 * density
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            // Volet des notifications : ouvert pendant le glissement, sans attendre le lever du doigt.
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (e1 == null || swipeHandled || drawerOpen || popup != null || openFolderId != null) return false
                val down = e2.rawY - e1.rawY
                if (down < notificationDistance || down < abs(e2.rawX - e1.rawX) * 1.5f) return false
                swipeHandled = true
                expandNotifications()
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || swipeHandled || popup != null || openFolderId != null) return false
                val dx = e2.rawX - e1.rawX
                val dy = e2.rawY - e1.rawY
                if (drawerOpen) {
                    // Tiroir : glisser vers le bas, en haut de la liste, le ferme.
                    if (dy >= minDistance && vy >= minVelocity && abs(vy) >= abs(vx) * 1.5f && !b.drawerList.canScrollVertically(-1)) {
                        closeDrawer(); return true
                    }
                    return false
                }
                // Glisser à gauche ou à droite : page suivante ou précédente.
                if (abs(dx) >= minDistance && abs(vx) >= minVelocity && abs(vx) > abs(vy) * 1.5f) {
                    goToPage(page + if (dx < 0) 1 else -1)
                    return true
                }
                if (abs(dy) < minDistance || abs(vy) < minVelocity || abs(vy) < abs(vx) * 1.5f) return false
                // Vers le haut : le tiroir ; vers le bas : les notifications.
                if (dy < 0) openDrawer() else expandNotifications()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (drawerOpen || openFolderId != null || popup != null || hitsInteractive(e)) return
                // Le menu s'ouvre au lever du doigt : ouvert sous le doigt, il prendrait le relâchement pour un choix.
                b.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                pendingMenuAt = floatArrayOf(e.rawX, e.rawY)
            }
        })
    }

    /** Vrai quand le geste en cours a déjà ouvert le volet des notifications. */
    private var swipeHandled = false

    /** Position d'un appui long sur le fond, en attente du lever du doigt. */
    private var pendingMenuAt: FloatArray? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) swipeHandled = false
        gestures.onTouchEvent(ev)
        val handled = super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> pendingMenuAt = null
            MotionEvent.ACTION_CANCEL -> pendingMenuAt = null
            MotionEvent.ACTION_UP -> pendingMenuAt?.let { (x, y) ->
                pendingMenuAt = null
                menu.showLauncherMenu(b.menuAnchor, x, y)
            }
        }
        return handled
    }

    /** Vrai si le doigt est sur une icône (elle a son propre appui long). */
    private fun hitsInteractive(e: MotionEvent): Boolean {
        val views = b.grid.cells.asSequence().map { it.root }.filter { it.tag != null }
        val loc = IntArray(2)
        return views.any { v ->
            v.getLocationOnScreen(loc)
            e.rawX >= loc[0] && e.rawX < loc[0] + v.width && e.rawY >= loc[1] && e.rawY < loc[1] + v.height
        }
    }

    @SuppressLint("WrongConstant")
    private fun expandNotifications() {
        try {
            val sbm = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sbm)
        } catch (_: Exception) {
            // API cachée indisponible : on ne fait rien.
        }
    }

    // ------------------------------------------------------------------ tiroir

    fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        popup?.dismiss()
        val d = b.drawer
        d.animate().cancel()
        d.translationY = b.root.height * 0.12f
        d.alpha = 0f
        d.isVisible = true
        d.animate().translationY(0f).alpha(1f).setDuration(220)
            .setInterpolator(DecelerateInterpolator(2f)).withEndAction(null).start()
        b.home.animate().alpha(0f).setDuration(160).start()
    }

    fun closeDrawer(animate: Boolean = true) {
        if (!drawerOpen) return
        drawerOpen = false
        val d = b.drawer
        d.animate().cancel()
        b.home.animate().cancel()
        b.drawerList.stopScroll()
        clearSearch()
        val done = Runnable {
            d.isVisible = false
            b.drawerList.scrollToPosition(0)
        }
        if (animate) {
            d.animate().translationY(b.root.height * 0.12f).alpha(0f).setDuration(170)
                .setInterpolator(DecelerateInterpolator()).withEndAction(done).start()
            b.home.animate().alpha(1f).setDuration(200).start()
        } else {
            done.run()
            b.home.alpha = 1f
        }
    }

    // ------------------------------------------------------------------ lancement

    fun launch(app: AppEntry, from: View) {
        val bounds = Rect().also { from.getGlobalVisibleRect(it) }
        val opts = ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.width, from.height).toBundle()
        try {
            launcherApps.startMainActivity(app.component, Process.myUserHandle(), bounds, opts)
        } catch (_: Exception) {
            toast("Impossible d'ouvrir ${labelOf(app)}")
        }
    }

    fun showAppMenu(app: AppEntry, anchor: View, where: AppMenu.Where) = menu.showForApp(app, anchor, where)

    fun uninstall(app: AppEntry) {
        start(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)))
    }

    fun openAppInfo(app: AppEntry) {
        try {
            launcherApps.startAppDetailsActivity(app.component, Process.myUserHandle(), null, null)
        } catch (_: Exception) {
            toast("Infos indisponibles")
        }
    }

    /** Lance une activité ; renvoie faux si aucune app ne sait la traiter. */
    fun start(intent: Intent, quiet: Boolean = false): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        if (!quiet) toast("Aucune application pour ça")
        false
    } catch (_: SecurityException) {
        if (!quiet) toast("Action refusée par le système")
        false
    }

    /** Réglages de la suite s'il est installé, sinon les Paramètres d'Android. */
    fun openSettings() {
        val i = packageManager.getLaunchIntentForPackage(AppRepository.SUITE_SETTINGS) ?: Intent(Settings.ACTION_SETTINGS)
        start(i)
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private companion object {
        /** Reçu par Réglages (ThemeToggleReceiver). */
        const val TOGGLE_THEME = "fr.reglages.action.TOGGLE_THEME"
        /** Valeur sentinelle : aucun fond encore appliqué. */
        const val UNSET = 1
    }
}
