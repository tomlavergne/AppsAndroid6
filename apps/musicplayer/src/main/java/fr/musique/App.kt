package fr.musique

import android.app.Application
import fr.musique.data.LibraryRepository
import fr.musique.data.Prefs
import fr.musique.data.UserData
import fr.musique.tags.TagEditor
import fr.musique.ui.common.ArtLoader

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var library: LibraryRepository
    lateinit var userData: UserData
    lateinit var tagEditor: TagEditor
    lateinit var art: ArtLoader

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        library = LibraryRepository(this)
        userData = UserData(this)
        tagEditor = TagEditor(this)
        art = ArtLoader(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
