package fr.navigateur

import android.app.Application
import fr.navigateur.browser.Browser
import fr.navigateur.data.Db
import fr.navigateur.data.Prefs
import fr.suite.core.ui.SuiteTheme
import java.util.concurrent.Executors

class App : Application() {
    lateinit var prefs: Prefs
    val db by lazy { Db(this) }

    /** Le moteur et les onglets : créés à la première ouverture de l'écran, jamais dans les processus du moteur. */
    val browser by lazy { Browser(this) }

    private val pool = Executors.newSingleThreadExecutor()

    /** Écritures en base hors de l'écran, dans l'ordre. */
    fun io(block: () -> Unit) { pool.execute { runCatching(block) } }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
