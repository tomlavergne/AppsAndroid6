package fr.auth

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import fr.auth.data.Prefs
import fr.auth.vault.Vault
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())
    private var started = 0

    /** Plus aucun écran de l'app visible depuis un moment : le coffre se referme. */
    private val autoLock = Runnable { Vault.lock() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { started++; main.removeCallbacks(autoLock) }
            override fun onActivityStopped(a: Activity) {
                started--
                // Un court délai : la demande de code du téléphone, ou un aller-retour pour coller le code.
                if (started <= 0) main.postDelayed(autoLock, LOCK_DELAY_MS)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private val clearClip = Runnable {
        val cm = getSystemService(ClipboardManager::class.java) ?: return@Runnable
        val clip = cm.primaryClip ?: return@Runnable
        // Seulement si le presse-papiers contient encore notre code.
        if (clip.description?.label == CLIP_LABEL && clip.itemCount > 0 && clip.getItemAt(0).text?.toString() == lastCopied) {
            cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
        lastCopied = null
    }
    private var lastCopied: String? = null

    /** Copie un code ; le presse-papiers est vidé au bout d'une minute. */
    fun copy(code: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(CLIP_LABEL, code)
        // Android 13+ : le code n'apparaît pas dans l'aperçu du presse-papiers.
        if (android.os.Build.VERSION.SDK_INT >= 24) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        lastCopied = code
        main.removeCallbacks(clearClip)
        main.postDelayed(clearClip, CLIP_MS)
    }

    companion object {
        lateinit var instance: App
            private set
        private const val LOCK_DELAY_MS = 30_000L
        private const val CLIP_MS = 60_000L
        private const val CLIP_LABEL = "Authentificateur"
    }
}
