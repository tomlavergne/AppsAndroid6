package fr.musique

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import fr.musique.data.Track
import fr.musique.databinding.ActivityMainBinding
import fr.musique.ui.DetailFragment
import fr.musique.ui.common.Accent
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.SelectionHost
import fr.musique.ui.common.SwipeAction
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.widget.TooltipCompat
import fr.musique.ui.editor.TagEditorSheet
import fr.musique.ui.library.LibraryFragment
import fr.musique.ui.nowplaying.NowPlayingFragment
import fr.musique.ui.nowplaying.TrackActionsSheet
import fr.musique.ui.playlists.PlaylistsFragment
import fr.musique.ui.search.SearchFragment
import fr.musique.ui.settings.SettingsFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    lateinit var b: ActivityMainBinding
        private set
    val vm: MainViewModel by viewModels()

    private val tabs = linkedMapOf(
        R.id.nav_library to "library",
        R.id.nav_playlists to "playlists",
        R.id.nav_search to "search",
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkPermission() }

    val playerOpen get() = b.fullPlayer.visibility == View.VISIBLE

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (id, tag) -> if (fm.findFragmentByTag(tag) == null) tx.add(R.id.tabs, createTab(id), tag) }
        if (fm.findFragmentByTag("player") == null) tx.add(R.id.fullPlayer, NowPlayingFragment(), "player")
        tx.commitNow()

        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        b.bottomNav.setOnItemReselectedListener { clearDetails() }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_library
        b.bottomNav.selectedItemId = start
        showTab(start)
        if (savedInstanceState?.getBoolean("playerOpen") == true) b.fullPlayer.visibility = View.VISIBLE

        b.grant.setOnClickListener { requestPermission() }
        bindMiniPlayer()
        bindSelectionBar()
        onBackPressedDispatcher.addCallback(this, back)
        checkPermission(request = savedInstanceState == null)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) {
            intent.removeExtra(EXTRA_OPEN_PLAYER)
            b.root.post { openPlayer() }
        }
    }

    override fun onStart() {
        super.onStart()
        // Fichiers ajoutés depuis le PC, etc. : la requête MediaStore est rapide.
        if (hasPermission()) vm.app.library.reload()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
        outState.putBoolean("playerOpen", playerOpen)
    }

    // ---------------------------------------------------------------- permission

    private fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun hasPermission() = ContextCompat.checkSelfPermission(this, permissions()[0]) == PackageManager.PERMISSION_GRANTED

    private fun requestPermission() = permissionLauncher.launch(permissions())

    private fun checkPermission(request: Boolean = false) {
        if (hasPermission()) {
            b.permission.visibility = View.GONE
            vm.app.library.reload()
        } else {
            b.permission.visibility = View.VISIBLE
            if (request) requestPermission()
        }
    }

    // ---------------------------------------------------------------- navigation

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_playlists -> PlaylistsFragment()
        R.id.nav_search -> SearchFragment()
        else -> LibraryFragment()
    }

    private fun showTab(id: Int) {
        selection?.clearSelection()
        clearDetails()
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    fun openTab(id: Int) {
        closePlayer()
        b.bottomNav.selectedItemId = id
    }

    private fun clearDetails() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
    }

    /** Ouvre un écran de détail au-dessus de l'onglet courant. */
    fun push(f: Fragment) {
        selection?.clearSelection()
        closePlayer()
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(R.anim.enter, R.anim.exit, R.anim.pop_enter, R.anim.pop_exit)
            .replace(R.id.detail, f)
            .addToBackStack(null)
            .commit()
    }

    fun openSettings() = push(SettingsFragment())

    fun openAlbum(t: Track) {
        val lib = vm.library.value ?: return
        lib.albums.firstOrNull { it.key == t.albumKey }?.let { push(DetailFragment.album(it.key)) }
    }

    fun openArtist(t: Track) {
        val lib = vm.library.value ?: return
        lib.artists.firstOrNull { it.tracks.any { x -> x.path == t.path } }?.let { push(DetailFragment.artist(it.key)) }
    }

    fun trackMenu(t: Track, playlistId: Long = -1, index: Int = -1) {
        if (supportFragmentManager.findFragmentByTag("actions") != null) return
        TrackActionsSheet.newInstance(t.path, playlistId, index).show(supportFragmentManager, "actions")
    }

    fun editTags(paths: List<String>) {
        if (paths.isEmpty() || supportFragmentManager.findFragmentByTag("editor") != null) return
        TagEditorSheet.newInstance(paths).show(supportFragmentManager, "editor")
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                selection != null -> selection?.clearSelection()
                playerOpen -> closePlayer()
                supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
                b.bottomNav.selectedItemId != R.id.nav_library -> b.bottomNav.selectedItemId = R.id.nav_library
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
    }

    // ---------------------------------------------------------------- lecteur

    fun openPlayer() {
        if (playerOpen || vm.player.state.value.path == null) return
        val v = b.fullPlayer
        v.translationY = b.root.height.toFloat()
        v.visibility = View.VISIBLE
        v.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    fun closePlayer() {
        if (!playerOpen) return
        val v = b.fullPlayer
        v.animate().translationY(b.root.height.toFloat()).setDuration(200).setInterpolator(AccelerateInterpolator())
            .withEndAction { v.visibility = View.INVISIBLE; v.translationY = 0f }.start()
    }

    private fun bindMiniPlayer() {
        b.mini.setOnClickListener { openPlayer() }
        bindMiniSwipe()
        b.fullPlayer.onDismiss = { closePlayer() }
        b.miniPlay.setOnClickListener { vm.player.togglePlay() }
        b.miniNext.setOnClickListener { vm.player.next() }
        var shownPath: String? = null
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.player.state.collect { s ->
                        b.mini.visibility = if (s.path == null || selection != null) View.GONE else View.VISIBLE
                        if (s.path == null && playerOpen) closePlayer()
                        b.miniTitle.text = s.title
                        b.miniArtist.text = s.artist
                        b.miniPlay.setIconResource(if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                        if (s.path != shownPath) {
                            shownPath = s.path
                            vm.app.art.load(b.miniArt, vm.track(s.path), 44)
                        }
                    }
                }
                launch {
                    // La pochette change après une édition (date de modification) ou au chargement de la bibliothèque.
                    vm.library.collect { vm.app.art.load(b.miniArt, vm.track(vm.player.state.value.path), 44) }
                }
                launch {
                    while (true) {
                        val d = vm.player.state.value.duration
                        b.miniProgress.progress = if (d > 0) (vm.player.position * 1000 / d).toInt() else 0
                        delay(500)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- sélection multiple

    private var selection: SelectionHost? = null

    /** Appelé par un écran quand sa sélection change ; une seule sélection active à la fois. */
    fun onSelectionChanged(host: SelectionHost) {
        if (host.selectionCount() == 0) {
            if (selection === host) selection = null
        } else if (selection !== host) {
            selection?.clearSelection()
            selection = host
        }
        val s = selection
        b.selectionBar.visibility = if (s != null) View.VISIBLE else View.GONE
        b.mini.visibility = if (s == null && vm.player.state.value.path != null) View.VISIBLE else View.GONE
        if (s != null) {
            val n = s.selectionCount()
            b.selCount.text = if (n > 1) "$n sélectionnés" else "1 sélectionné"
            val allLiked = s.selectedTracks().all { vm.userData.isLiked(it.path) }
            b.selLike.setIconResource(if (allLiked) R.drawable.ic_heart else R.drawable.ic_heart_outline)
            b.selLike.contentDescription = if (allLiked) "Retirer des titres likés" else "J'aime"
        }
    }

    private fun bindSelectionBar() {
        listOf(b.selNext, b.selQueue, b.selPlaylist, b.selLike, b.selEdit, b.selClose)
            .forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        fun act(block: (List<Track>) -> Unit) {
            val s = selection ?: return
            val tracks = s.selectedTracks()
            s.clearSelection()
            if (tracks.isNotEmpty()) block(tracks)
        }
        b.selClose.setOnClickListener { selection?.clearSelection() }
        b.selAll.setOnClickListener { selection?.selectAll() }
        b.selNext.setOnClickListener {
            act { vm.player.playNext(it); snack(Fmt.count(it.size, "titre sera lu", "titres seront lus") + " ensuite") }
        }
        b.selQueue.setOnClickListener {
            act { vm.player.addToQueue(it); snack(Fmt.count(it.size, "titre ajouté", "titres ajoutés") + " à la file") }
        }
        b.selPlaylist.setOnClickListener { act { pickPlaylist(it.map { t -> t.path }) } }
        b.selLike.setOnClickListener {
            act { ts ->
                val like = !ts.all { vm.userData.isLiked(it.path) }
                vm.userData.setLiked(ts.map { it.path }, like)
                snack(Fmt.count(ts.size, "titre", "titres") + if (like) " ajoutés aux likés" else " retirés des likés")
            }
        }
        b.selEdit.setOnClickListener { act { ts -> editTags(ts.map { it.path }.distinct()) } }
    }

    /** Actions rapides par glissement d'un titre. */
    fun swipePlayNext() = SwipeAction(R.drawable.ic_play_next, "Lire ensuite") { r, _ ->
        vm.player.playNext(listOf(r.track))
        snack("« ${r.track.title} » sera lu ensuite")
    }

    fun swipeQueue() = SwipeAction(R.drawable.ic_queue, "Ajouter à la file") { r, _ ->
        vm.player.addToQueue(listOf(r.track))
        snack("« ${r.track.title} » ajouté à la file")
    }

    /** Choix d'une playlist (ou création) pour y ajouter des titres. */
    fun pickPlaylist(paths: List<String>) {
        val playlists = vm.userData.playlists.value
        val names = arrayOf("+ Nouvelle playlist") + playlists.map { it.name }
        MaterialAlertDialogBuilder(this)
            .setTitle("Ajouter à une playlist")
            .setItems(names) { _, i ->
                if (i == 0) {
                    DetailFragment.promptName(this, "Nouvelle playlist") { name ->
                        vm.userData.createPlaylist(name, paths)
                        snack("Ajouté à « $name »")
                    }
                } else {
                    val p = playlists[i - 1]
                    vm.userData.addToPlaylist(p.id, paths)
                    snack("Ajouté à « ${p.name} »")
                }
            }
            .show()
    }

    /** Glisser le mini-lecteur : vers la gauche = suivant, vers la droite = précédent. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun bindMiniSwipe() {
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        val content = b.mini.getChildAt(0)
        var downX = 0f
        var downY = 0f
        var dragging = false
        var moved = false // un glissement (même vertical) annule le toucher
        b.mini.setOnTouchListener { v, e ->
            val dx = e.rawX - downX
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; dragging = false; moved = false
                    v.isPressed = true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!moved && kotlin.math.hypot(dx, e.rawY - downY) > slop) {
                        moved = true
                        v.isPressed = false
                    }
                    if (!dragging && kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(e.rawY - downY)) {
                        dragging = true
                        v.isPressed = false
                        v.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        content.translationX = dx
                        content.alpha = 1f - (kotlin.math.abs(dx) / v.width).coerceAtMost(0.8f)
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    val up = e.actionMasked == android.view.MotionEvent.ACTION_UP
                    if (dragging && up && kotlin.math.abs(dx) > v.width * 0.3f) {
                        val toNext = dx < 0
                        val w = v.width.toFloat()
                        content.animate().translationX(if (toNext) -w else w).alpha(0f).setDuration(120).withEndAction {
                            if (toNext) vm.player.next() else vm.player.previousTrack()
                            content.translationX = if (toNext) w * 0.5f else -w * 0.5f
                            content.animate().translationX(0f).alpha(1f).setDuration(180)
                                .setInterpolator(DecelerateInterpolator()).start()
                        }.start()
                    } else if (dragging) {
                        content.animate().translationX(0f).alpha(1f).setDuration(150).start()
                    } else if (up && !moved) {
                        v.performClick()
                    }
                    dragging = false
                }
            }
            true
        }
    }

    fun snack(text: String) {
        Snackbar.make(b.content, text, Snackbar.LENGTH_LONG)
            .setAnchorView(
                when {
                    b.selectionBar.visibility == View.VISIBLE -> b.selectionBar
                    b.mini.visibility == View.VISIBLE -> b.mini
                    else -> b.bottomNav
                }
            )
            .show()
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}
