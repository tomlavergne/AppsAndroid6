package fr.telephone

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import fr.telephone.data.Contacts
import fr.telephone.data.Prefs
import fr.telephone.data.Store
import fr.telephone.notif.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var store: Store
    lateinit var contacts: Contacts

    /** Écritures et lectures qui ne doivent pas dépendre d'un écran. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _changes = MutableStateFlow(0L)
    /** Incrémenté quand le journal d'appels ou les contacts changent : les écrans se rechargent. */
    val changes: StateFlow<Long> = _changes

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        fr.suite.core.ui.SuiteTheme.follow(this) { prefs.applyTheme() }
        store = Store(this)
        contacts = Contacts(this)
        Notifier.createChannels(this)
        observe()
    }

    private var logObserved = false
    private var contactsObserved = false

    /**
     * Suit le journal d'appels et les contacts. Sans autorisation, Android refuse l'abonnement :
     * on réessaie après l'accord (MainActivity).
     */
    fun observe() {
        val main = Handler(Looper.getMainLooper())
        if (!logObserved && checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            logObserved = runCatching {
                contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, object : ContentObserver(main) {
                    override fun onChange(selfChange: Boolean) = touch()
                })
            }.isSuccess
        }
        if (!contactsObserved && contacts.allowed()) {
            contactsObserved = runCatching {
                contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, object : ContentObserver(main) {
                    override fun onChange(selfChange: Boolean) { contacts.clear(); touch() }
                })
            }.isSuccess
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
