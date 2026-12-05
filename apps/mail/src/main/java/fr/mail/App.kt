package fr.mail

import android.app.Activity
import android.app.Application
import android.os.Bundle
import fr.mail.data.Db
import fr.mail.data.Prefs
import fr.mail.sync.Notifier
import fr.mail.sync.Work
import fr.suite.core.ui.SuiteTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var db: Db

    /** Relèves, actions et envois qui ne dépendent pas d'un écran. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _changes = MutableStateFlow(0L)
    /** Augmente à chaque changement de la base : les écrans se rechargent. */
    val changes: StateFlow<Long> = _changes

    /** Un écran de l'app est visible : pas de notification de nouveaux messages. */
    @Volatile var visible = false
        private set
    private var started = 0

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        db = Db(this)
        Notifier.channels(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { started++; visible = true }
            override fun onActivityStopped(a: Activity) { started--; visible = started > 0 }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        Work.schedulePeriodic()
    }

    /** Action faite dans un fil puis refermé : la liste propose « Annuler » (texte, annulation, heure). */
    @Volatile var lastUndo: Triple<String, fr.mail.sync.Ops.Undo, Long>? = null

    fun touch() { _changes.value = _changes.value + 1 }

    companion object {
        lateinit var instance: App
            private set
    }
}
