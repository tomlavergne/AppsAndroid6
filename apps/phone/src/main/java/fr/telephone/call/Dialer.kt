package fr.telephone.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

/** Appels sortants : toujours par la SIM choisie dans Android. */
object Dialer {
    private fun telecom(ctx: Context) = ctx.getSystemService(TelecomManager::class.java)

    private fun canCall(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Appelle [number] ; false si Android refuse (autorisation manquante, pas de téléphonie). */
    fun call(ctx: Context, number: String): Boolean = place(ctx, Uri.fromParts("tel", number.trim(), null))

    fun voicemail(ctx: Context): Boolean = place(ctx, Uri.fromParts("voicemail", "", null))

    // Autorisation vérifiée juste avant (canCall).
    @SuppressLint("MissingPermission")
    private fun place(ctx: Context, uri: Uri): Boolean {
        if (!canCall(ctx)) return false
        return runCatching { telecom(ctx).placeCall(uri, Bundle()); true }.getOrDefault(false)
    }

    /** Numéro de la messagerie vocale de la SIM par défaut, s'il est connu. */
    fun voicemailNumber(ctx: Context): String? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching { ctx.getSystemService(TelephonyManager::class.java).voiceMailNumber }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Ouvre l'app SMS sur une conversation avec [number]. */
    fun sms(ctx: Context, number: String): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /** Annule la notification d'appels manqués (celle d'Android 6-7 comprise). Réservé au composeur par défaut. */
    @SuppressLint("MissingPermission")
    fun cancelMissedNotification(ctx: Context) {
        runCatching { telecom(ctx).cancelMissedCallsNotification() }
    }
}
