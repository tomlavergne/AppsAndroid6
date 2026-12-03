package fr.telephone.ui

import fr.telephone.R
import fr.telephone.data.CallEntry

/** Icône et libellé d'un type d'appel du journal. */
object CallUi {
    fun icon(type: Int): Int = when (type) {
        CallEntry.INCOMING, CallEntry.ANSWERED_EXTERNALLY -> R.drawable.ic_call_received
        CallEntry.OUTGOING -> R.drawable.ic_call_made
        CallEntry.MISSED -> R.drawable.ic_call_missed
        CallEntry.VOICEMAIL -> R.drawable.ic_voicemail
        CallEntry.REJECTED, CallEntry.BLOCKED -> R.drawable.ic_block
        else -> R.drawable.ic_call
    }

    fun label(type: Int): String = when (type) {
        CallEntry.INCOMING -> "Entrant"
        CallEntry.OUTGOING -> "Sortant"
        CallEntry.MISSED -> "Manqué"
        CallEntry.VOICEMAIL -> "Messagerie vocale"
        CallEntry.REJECTED -> "Refusé"
        CallEntry.BLOCKED -> "Bloqué"
        CallEntry.ANSWERED_EXTERNALLY -> "Répondu sur un autre appareil"
        else -> "Appel"
    }

    /** Ligne d'un appel dans la fiche : « Entrant · 2 min 05 s ». */
    fun summary(c: CallEntry): String {
        val talked = c.type == CallEntry.INCOMING || c.type == CallEntry.OUTGOING
        return if (talked && c.duration > 0) "${label(c.type)} · ${Fmt.duration(c.duration)}"
        else if (c.type == CallEntry.OUTGOING) "Sortant · sans réponse"
        else label(c.type)
    }
}
