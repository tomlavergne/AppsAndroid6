package fr.messages

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import fr.messages.data.Contacts
import fr.messages.data.Prefs
import fr.messages.data.Store
import fr.messages.data.Threads
import fr.messages.notif.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var store: Store
    lateinit var contacts: Contacts

    /** Envois, réceptions et écritures qui ne doivent pas dépendre d'un écran. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _changes = MutableStateFlow(0L)
    /** Incrémenté à chaque changement dans la base des messages (ou des contacts) : les écrans se rechargent. */
    val changes: StateFlow<Long> = _changes

    /** Conversation ouverte à l'écran : pas de notification pour elle. */
    @Volatile var visibleThread = -1L

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        store = Store(this)
        contacts = Contacts(this)
        Notifier.createChannels(this)
        scope.launch { store.reloadAll() }
        val main = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = touch()
        }
        listOf(Threads.ROOT, Telephony.Sms.CONTENT_URI, Telephony.Mms.CONTENT_URI).forEach {
            runCatching { contentResolver.registerContentObserver(it, true, observer) }
        }
        runCatching {
            contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) { contacts.clear(); touch() }
            })
        }
    }

    /** Signale un changement (aussi après une autorisation accordée). */
    fun touch() {
        _changes.value = _changes.value + 1
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
