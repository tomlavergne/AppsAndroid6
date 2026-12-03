package fr.contacts

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.LruCache
import fr.contacts.data.Prefs
import fr.contacts.notif.BirthdayReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var prefs: Prefs

    /** Écritures qui ne doivent pas dépendre d'un écran. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _changes = MutableStateFlow(0L)
    /** Incrémenté quand les contacts changent (ici ou ailleurs) : les écrans se rechargent. */
    val changes: StateFlow<Long> = _changes

    private val photos = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        BirthdayReminder.createChannel(this)
        scope.launch { runCatching { BirthdayReminder.schedule(this@App) } }
        observe()
    }

    private var observed = false

    /** Suit les contacts ; sans autorisation Android refuse l'abonnement : on réessaie après l'accord. */
    fun observe() {
        if (observed || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return
        observed = runCatching {
            contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    photos.evictAll(); touch()
                }
            })
        }.isSuccess
    }

    fun touch() {
        _changes.value = _changes.value + 1
    }

    /** Vignette d'un contact (PHOTO_THUMBNAIL_URI ou PHOTO_URI), en cache. Bloquant. */
    fun photo(uri: String?): Bitmap? {
        uri ?: return null
        photos.get(uri)?.let { return it }
        return runCatching { contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } }
            .getOrNull()?.also { photos.put(uri, it) }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
