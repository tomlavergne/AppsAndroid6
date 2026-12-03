package fr.seances

import android.app.Application
import fr.seances.data.Prefs
import fr.seances.data.Store
import fr.seances.workout.RestTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var store: Store

    /** Écritures en base indépendantes d'un écran (une série enregistrée ne doit jamais être perdue). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        store = Store(this)
        RestTimer.createChannel(this)
        scope.launch { store.reloadAll() }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
