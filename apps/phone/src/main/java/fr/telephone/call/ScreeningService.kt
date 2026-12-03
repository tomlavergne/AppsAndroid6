package fr.telephone.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import fr.telephone.data.Screening

/**
 * Filtrage des appels entrants (Android 7+) : rejet sans sonnerie, l'appel reste dans le journal.
 * Les numéros de la liste bloquée du système sont déjà rejetés par Android.
 */
@RequiresApi(24)
class ScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val incoming = Build.VERSION.SDK_INT < 29 || details.callDirection == Call.Details.DIRECTION_INCOMING
        val verdict = if (incoming) runCatching { Filter.verdict(this, details.handle, details.handlePresentation) }.getOrDefault(Screening.Verdict.ALLOW)
        else Screening.Verdict.ALLOW
        val response = CallResponse.Builder()
        if (verdict != Screening.Verdict.ALLOW) {
            response.setDisallowCall(true).setRejectCall(true).setSkipCallLog(false).setSkipNotification(true)
        }
        respondToCall(details, response.build())
    }
}
