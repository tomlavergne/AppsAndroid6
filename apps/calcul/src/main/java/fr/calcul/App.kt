package fr.calcul

import android.app.Application
import fr.calcul.data.Prefs
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var prefs: Prefs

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
