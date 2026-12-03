package fr.lecture

import android.app.Application
import fr.lecture.data.Library
import fr.lecture.data.Prefs
import fr.lecture.data.UserData
import fr.lecture.ui.CoverLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var userData: UserData
    lateinit var library: Library
    lateinit var covers: CoverLoader

    /** Travaux de fond indépendants d'un écran (enregistrement de la position, etc.). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        userData = UserData(this)
        library = Library(this, userData, prefs)
        covers = CoverLoader(library)
        scope.launch { userData.reload() }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
