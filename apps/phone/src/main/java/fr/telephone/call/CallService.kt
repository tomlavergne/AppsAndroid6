package fr.telephone.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import fr.telephone.data.Screening
import fr.telephone.notif.Notifier
import fr.telephone.ui.InCallActivity

/**
 * Écran d'appel de l'app : Telecom se relie à ce service pour chaque appel (si l'app est le
 * composeur par défaut). La sonnerie et la vibration restent jouées par Android.
 */
class CallService : InCallService() {
    /** Appels rejetés par le filtre sous Android 6 : ni écran ni notification. */
    private val screened = HashSet<Call>()

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = update()
        override fun onDetailsChanged(call: Call, details: Call.Details) = update()
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = update()
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) = update()
        override fun onParentChanged(call: Call, parent: Call?) = update()
    }

    override fun onCreate() {
        super.onCreate()
        Calls.service = this
    }

    override fun onDestroy() {
        if (Calls.service === this) Calls.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        // Android 6 n'a pas de CallScreeningService : le filtre s'applique ici, au tout début de la sonnerie.
        if (Build.VERSION.SDK_INT < 24 && call.st() == Call.STATE_RINGING) {
            val v = runCatching { Filter.verdict(this, call.details.handle, call.details.handlePresentation) }.getOrDefault(Screening.Verdict.ALLOW)
            if (v != Screening.Verdict.ALLOW) {
                screened += call
                call.reject(false, null)
                return
            }
        }
        call.registerCallback(callback)
        Calls.add(call)
        // Appel entrant : la notification plein écran suffit sous Android 10+, où les apps en arrière-plan
        // ne peuvent plus ouvrir d'écran ; avant, l'écran d'appel s'ouvre directement.
        if (call.st() != Call.STATE_RINGING || Build.VERSION.SDK_INT < 29 || Calls.top().size > 1) {
            runCatching { startActivity(InCallActivity.intent(this)) }
        }
        Notifier.updateCall(this)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        if (screened.remove(call)) return
        call.unregisterCallback(callback)
        Calls.remove(call)
        Notifier.updateCall(this)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        Calls.setAudio(audioState)
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        startActivity(InCallActivity.intent(this))
    }

    private fun update() {
        Calls.changed()
        Notifier.updateCall(this)
    }
}
