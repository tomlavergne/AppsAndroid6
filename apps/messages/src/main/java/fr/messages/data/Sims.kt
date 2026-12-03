package fr.messages.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

/** Cartes SIM actives (double SIM) et SmsManager correspondant. */
object Sims {
    @SuppressLint("MissingPermission")
    fun list(ctx: Context): List<Sim> = try {
        val sm = ctx.getSystemService(SubscriptionManager::class.java)
        sm.activeSubscriptionInfoList.orEmpty().map { info ->
            val number = if (Build.VERSION.SDK_INT >= 33) {
                runCatching { sm.getPhoneNumber(info.subscriptionId) }.getOrDefault("")
            } else {
                @Suppress("DEPRECATION") info.number.orEmpty()
            }
            Sim(info.subscriptionId, info.simSlotIndex, info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: "SIM ${info.simSlotIndex + 1}", number)
        }.sortedBy { it.slot }
    } catch (_: Exception) {
        emptyList()
    }

    /** Numéros de l'utilisateur quand le téléphone les connaît (souvent vide). */
    fun ownNumbers(ctx: Context): List<String> = list(ctx).map { it.number }.filter { it.isNotBlank() }

    /** SIM à utiliser : celle demandée, sinon celle des réglages de l'app, sinon celle d'Android. */
    fun resolve(ctx: Context, prefs: Prefs, requested: Int): Int {
        val sims = list(ctx)
        if (requested >= 0 && sims.any { it.subId == requested }) return requested
        if (prefs.defaultSim >= 0 && sims.any { it.subId == prefs.defaultSim }) return prefs.defaultSim
        return -1
    }

    fun manager(ctx: Context, subId: Int): SmsManager = when {
        Build.VERSION.SDK_INT >= 31 -> {
            val base = ctx.getSystemService(SmsManager::class.java)
            if (subId >= 0) base.createForSubscriptionId(subId) else base
        }
        subId >= 0 -> @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)
        else -> @Suppress("DEPRECATION") SmsManager.getDefault()
    }

    /** SIM d'arrivée d'un SMS ou d'un avis de MMS. */
    fun fromIntent(intent: Intent): Int =
        intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1))
}
