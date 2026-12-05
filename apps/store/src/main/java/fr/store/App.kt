package fr.store

import android.app.Application
import fr.store.data.Catalog
import fr.store.owner.Owner
import fr.store.data.Entry
import fr.store.data.Prefs
import fr.store.data.Repo
import fr.store.notif.Notifier
import fr.store.work.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Téléchargement ou installation en cours pour une app. */
sealed class Task {
    /** [progress] 0-100, ou -1 si inconnu. */
    data class Downloading(val progress: Int) : Task()
    object Installing : Task()
    data class Failed(val message: String) : Task()
}

class App : Application() {
    lateinit var prefs: Prefs

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile var catalog: Catalog? = null
        private set

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries

    private val _tasks = MutableStateFlow<Map<String, Task>>(emptyMap())
    val tasks: StateFlow<Map<String, Task>> = _tasks

    /** Dernière erreur de chargement du catalogue (null si tout va bien). */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val lock = Mutex()

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Avant les téléchargements : racines Let's Encrypt pour Android 6 et 7.0.
        fr.store.data.TrustBundle.install(this)
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        Notifier.createChannels(this)
        catalog = Repo.cached(this)
        recompute()
        catalog?.let { c -> scope.launch { protect(c) } }
        scope.launch { runCatching { UpdateWorker.schedule(this@App) } }
    }

    /** Recalcule l'état des apps depuis le catalogue connu (après une installation, par ex.). */
    fun recompute() {
        val c = catalog ?: return
        _entries.value = runCatching { Repo.entries(this, c, prefs.channel) }.getOrDefault(_entries.value)
    }

    /** Recharge le catalogue depuis le réseau ; garde la copie précédente en cas d'échec. Bloquant. */
    suspend fun refresh(): Boolean = lock.withLock {
        _loading.value = true
        try {
            // Appelé depuis l'interface : le réseau doit passer hors du fil principal.
            val c = withContext(Dispatchers.IO) {
                Repo.fetch(this@App, prefs.catalog).also {
                    runCatching { Repo.keepIcons(this@App, it) }
                    protect(it)
                }
            }
            catalog = c
            prefs.lastCheck = System.currentTimeMillis()
            _error.value = null
            recompute()
            true
        } catch (e: Exception) {
            android.util.Log.w("Store", "Catalogue injoignable", e)
            _error.value = e.message ?: e.javaClass.simpleName
            recompute()
            false
        } finally {
            _loading.value = false
        }
    }

    /** Mode géré : les apps indispensables installées ne peuvent pas être désinstallées. */
    fun protect(c: Catalog) {
        runCatching {
            Owner.protect(this, c.apps.filter { !it.removable && Repo.isInstalled(this, it.pkg) }.map { it.pkg })
        }
    }

    fun setTask(pkg: String, task: Task?) {
        _tasks.update { if (task == null) it - pkg else it + (pkg to task) }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
