package fr.telephone.call

import android.content.Context
import android.net.Uri
import android.telecom.TelecomManager
import fr.telephone.App
import fr.telephone.data.Blocklist
import fr.telephone.data.Screening

/** Applique les réglages de filtrage à un appel entrant (bloquant : quelques lectures en base). */
object Filter {
    fun verdict(ctx: Context, handle: Uri?, presentation: Int): Screening.Verdict {
        val app = App.instance
        val rules = app.prefs.rules()
        val number = handle?.schemeSpecificPart.orEmpty()
        val hidden = presentation != TelecomManager.PRESENTATION_ALLOWED || number.isBlank()
        // Sans accès aux contacts, personne ne serait « connu » : la règle des inconnus ne s'applique pas.
        val known = hidden.not() && (!app.contacts.allowed() || app.contacts.isKnown(number))
        val blocked = !hidden && Blocklist.isBlocked(ctx, number)
        return Screening.decide(number, hidden, known, blocked, rules)
    }
}
