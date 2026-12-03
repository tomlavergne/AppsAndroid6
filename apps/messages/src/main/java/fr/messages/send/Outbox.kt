package fr.messages.send

import android.content.Context
import fr.messages.App
import fr.messages.data.Sims
import fr.messages.mms.Attachment
import fr.messages.mms.Attachments
import fr.messages.mms.MmsSender
import fr.messages.mms.TooBigException
import fr.messages.sms.Gsm7
import fr.messages.sms.SmsSender

/**
 * Point d'entrée de tous les envois (conversation, notification, envoi programmé, réponse à un
 * appel). Choisit SMS ou MMS selon les destinataires, les pièces jointes et les réglages.
 * Bloquant : hors du fil principal.
 */
object Outbox {
    /** Renvoie null si l'envoi est parti, sinon un message d'erreur à afficher. */
    fun send(ctx: Context, addresses: List<String>, text: String, attachments: List<Attachment>, subId: Int): String? {
        val prefs = App.instance.prefs
        val to = addresses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (to.isEmpty()) return "Aucun destinataire"
        val body = (if (prefs.simplify) Gsm7.simplify(text) else text).trim()
        if (body.isEmpty() && attachments.isEmpty()) return "Message vide"
        val sub = Sims.resolve(ctx, prefs, subId)
        val asMms = attachments.isNotEmpty() || to.size > 1 || to.any { '@' in it } ||
            (prefs.mmsAfter > 0 && Gsm7.count(body).segments > prefs.mmsAfter)
        return try {
            if (!asMms) {
                SmsSender.send(ctx, to.single(), body, sub, prefs.deliveryReports) ?: return "Impossible d'enregistrer le message"
            } else {
                val media = Attachments.prepare(ctx, attachments, Attachments.maxSize(ctx, sub), body.toByteArray().size)
                MmsSender.send(ctx, to, body, media, sub, prefs.deliveryReports) ?: return "Impossible d'enregistrer le MMS"
            }
            null
        } catch (e: TooBigException) {
            e.message
        } catch (e: SecurityException) {
            "Messages doit être l'app SMS par défaut"
        } catch (e: Exception) {
            e.message ?: "Échec de l'envoi"
        }
    }
}
