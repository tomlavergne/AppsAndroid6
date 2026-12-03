package fr.reglages

import android.app.Application
import fr.reglages.data.ThemeStore
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var theme: ThemeStore

    override fun onCreate() {
        super.onCreate()
        instance = this
        theme = ThemeStore(this)
        SuiteTheme.applyMode(this)
        SuiteTheme.follow(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
