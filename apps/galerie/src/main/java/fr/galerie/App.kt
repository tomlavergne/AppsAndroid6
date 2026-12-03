package fr.galerie

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import fr.galerie.data.Media
import fr.galerie.data.MediaRepo
import fr.galerie.data.Prefs
import fr.galerie.data.Trash
import fr.galerie.ui.Thumbs
import fr.suite.core.ui.SuiteTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var prefs: Prefs

    /** Travaux qui ne doivent pas dépendre d'un écran (corbeille, enregistrements). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _library = MutableStateFlow<List<Media>?>(null)
    /** Toutes les photos et vidéos, de la plus récente à la plus ancienne ; null tant que rien n'est chargé. */
    val library: StateFlow<List<Media>?> = _library

    private val main = Handler(Looper.getMainLooper())
    private var loading: Job? = null
    private var observed = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        scope.launch { runCatching { Trash.purge(this@App) } }
    }

    /** Recharge la bibliothèque ; sans accès aux photos, elle reste vide. */
    fun reload() {
        if (!canRead(this)) return
        observe()
        loading?.cancel()
        loading = scope.launch { _library.value = MediaRepo.load(this@App) }
    }

    private val reloadLater = Runnable { Thumbs.clear(); reload() }

    /** Suit les changements faits ailleurs (photo prise, fichier copié…), regroupés sur une demi-seconde. */
    private fun observe() {
        if (observed) return
        val obs = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                main.removeCallbacks(reloadLater)
                main.postDelayed(reloadLater, 500)
            }
        }
        observed = runCatching {
            contentResolver.registerContentObserver(MediaRepo.IMAGES, true, obs)
            contentResolver.registerContentObserver(MediaRepo.VIDEOS, true, obs)
        }.isSuccess
    }

    companion object {
        lateinit var instance: App
            private set

        /** Autorisations demandées : lecture des photos et vidéos, et écriture avant Android 11 (corbeille, retouches). */
        val permissions: Array<String> = when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        fun canRead(ctx: Context) = permissions.take(if (Build.VERSION.SDK_INT >= 33) 2 else 1)
            .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        fun canWrite(ctx: Context) = permissions.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }
}
