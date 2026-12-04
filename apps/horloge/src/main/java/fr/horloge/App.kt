package fr.horloge

import android.app.Application
import fr.horloge.alarm.Notifs
import fr.horloge.alarm.Ring
import fr.horloge.alarm.Scheduler
import fr.horloge.data.Store
import fr.suite.core.ui.SuiteTheme
import kotlinx.coroutines.flow.MutableStateFlow

class App : Application() {
    lateinit var store: Store

    /** Sonnerie en cours (réveil ou minuteur), null sinon : l'écran de sonnerie la suit. */
    val ringing = MutableStateFlow<Ring?>(null)

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = Store(this)
        store.applyTheme()
        SuiteTheme.follow(this) { store.applyTheme() }
        Notifs.channels(this)
        // Filet de sécurité : la prochaine sonnerie est toujours programmée au lancement.
        Scheduler.reschedule(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
