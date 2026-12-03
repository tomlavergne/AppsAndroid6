package fr.telephone.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * État des appels en cours, tenu par [CallService] et lu par l'écran d'appel et les notifications.
 * Les objets Call changent sur place : [version] augmente à chaque changement.
 */
object Calls {
    private val _calls = MutableStateFlow<List<Call>>(emptyList())
    val calls: StateFlow<List<Call>> = _calls

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    private val _audio = MutableStateFlow<CallAudioState?>(null)
    val audio: StateFlow<CallAudioState?> = _audio

    /** Service relié par Telecom tant qu'il y a un appel (sortie audio, micro). */
    @Volatile var service: CallService? = null

    internal fun add(call: Call) { _calls.value = _calls.value + call; changed() }
    internal fun remove(call: Call) { _calls.value = _calls.value - call; changed() }
    internal fun setAudio(state: CallAudioState?) { _audio.value = state; changed() }
    internal fun changed() { _version.value = _version.value + 1 }

    /** Appels de premier niveau (une conférence compte pour un). */
    fun top(): List<Call> = _calls.value.filter { it.parent == null }

    fun ringing(): Call? = top().firstOrNull { it.st() == Call.STATE_RINGING }

    /** Appel à mettre en avant : entrant, sinon actif, sinon en cours de numérotation, sinon le premier. */
    fun primary(): Call? {
        val t = top()
        return t.firstOrNull { it.st() == Call.STATE_RINGING }
            ?: t.firstOrNull { it.st() == Call.STATE_ACTIVE }
            ?: t.firstOrNull { it.st() in OUTGOING }
            ?: t.firstOrNull()
    }

    fun secondary(): Call? {
        val p = primary() ?: return null
        return top().firstOrNull { it != p && it.st() != Call.STATE_DISCONNECTED }
    }

    fun answer(call: Call? = ringing()) = call?.answer(VideoProfile.STATE_AUDIO_ONLY)
    fun decline(call: Call? = ringing()) = call?.reject(false, null)

    fun hangup(call: Call? = primary()) {
        call ?: return
        if (call.st() == Call.STATE_RINGING) call.reject(false, null) else call.disconnect()
    }

    fun toggleHold(call: Call? = primary()) {
        call ?: return
        if (call.st() == Call.STATE_HOLDING) call.unhold()
        else if (call.can(Call.Details.CAPABILITY_HOLD)) call.hold()
    }

    /** Reprend l'appel en attente (l'autre passe en attente). */
    fun swap() {
        val active = primary() ?: return
        val held = secondary() ?: return
        if (active.can(Call.Details.CAPABILITY_SWAP_CONFERENCE)) active.swapConference()
        else held.unhold()
    }

    fun canMerge(): Boolean {
        val a = primary() ?: return false
        val h = secondary() ?: return false
        return h in a.conferenceableCalls || a in h.conferenceableCalls || a.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)
    }

    fun merge() {
        val a = primary() ?: return
        val h = secondary()
        when {
            h != null && h in a.conferenceableCalls -> a.conference(h)
            h != null && a in h.conferenceableCalls -> h.conference(a)
            a.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) -> a.mergeConference()
        }
    }

    fun dtmf(c: Char) {
        val call = primary() ?: return
        call.playDtmfTone(c)
        call.stopDtmfTone()
    }

    fun setMuted(on: Boolean) = service?.setMuted(on)
    fun setRoute(route: Int) = service?.setAudioRoute(route)

    val OUTGOING = setOf(Call.STATE_NEW, Call.STATE_CONNECTING, Call.STATE_DIALING, Call.STATE_PULLING_CALL, Call.STATE_SELECT_PHONE_ACCOUNT)
}

/** État d'un appel ; `Call.state` est remplacé par `details.state` à partir d'Android 12. */
@Suppress("DEPRECATION")
fun Call.st(): Int = if (Build.VERSION.SDK_INT >= 31) details.state else state

fun Call.can(capability: Int) = details.can(capability)

/** Numéro de l'appel, vide s'il est masqué. */
fun Call.number(): String = details.handle?.schemeSpecificPart.orEmpty()

fun Call.isHidden(): Boolean =
    details.handlePresentation != android.telecom.TelecomManager.PRESENTATION_ALLOWED || number().isBlank()
