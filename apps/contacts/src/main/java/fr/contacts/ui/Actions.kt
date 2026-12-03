package fr.contacts.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import fr.contacts.data.Card
import fr.contacts.data.Phone
import fr.contacts.data.Types
import fr.contacts.data.VCard
import java.io.File

/** Appeler, écrire, copier, partager. */
object Actions {
    fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    private fun start(ctx: Context, i: Intent, missing: String): Boolean = try {
        ctx.startActivity(i); true
    } catch (_: ActivityNotFoundException) {
        toast(ctx, missing); false
    } catch (_: SecurityException) {
        toast(ctx, missing); false
    }

    /** Appel direct si l'autorisation est là, sinon le clavier du téléphone avec le numéro. */
    fun call(ctx: Context, number: String) {
        val direct = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        start(ctx, Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), "Aucune app de téléphone")
    }

    /** Message à un ou plusieurs numéros (l'app SMS par défaut ouvre une conversation de groupe). */
    fun sms(ctx: Context, numbers: List<String>) {
        if (numbers.isEmpty()) return
        start(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + numbers.joinToString(";") { Uri.encode(it) })), "Aucune app de messages")
    }

    fun copy(ctx: Context, label: String, text: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        toast(ctx, "$label copié")
    }

    /** Partage en fichier .vcf (lu par tous les téléphones). */
    fun shareVcf(ctx: Context, cards: List<Card>, fileName: String) {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val safe = fileName.replace(Regex("[^\\p{L}0-9 _-]"), "").trim().ifEmpty { "contacts" }
        val file = File(dir, "$safe.vcf")
        file.writeText(VCard.write(cards))
        val uri = FileProvider.getUriForFile(ctx, "fr.contacts.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(ctx, Intent.createChooser(send, "Partager le contact"), "Aucune app pour partager")
    }

    /** Partage en texte : nom, numéros, e-mails. */
    fun shareText(ctx: Context, c: Card) {
        val text = buildString {
            append(c.displayName())
            c.phones.forEach { append("\n").append(Phone.display(it.value)).append(" (").append(Types.label(Types.PHONES, it)).append(")") }
            c.emails.forEach { append("\n").append(it.value) }
        }
        start(ctx, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partager le contact"),
            "Aucune app pour partager")
    }

    /** « 14 mars 1985 » ou « 14 mars ». */
    fun date(d: fr.contacts.data.Birthdays.Day): String {
        val months = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        return "${if (d.day == 1) "1er" else d.day.toString()} ${months[d.month - 1]}" + (d.year?.let { " $it" } ?: "")
    }

    /** Saisie d'une date : « 14/03/1985 » ou « 14/03 ». */
    fun dateInput(d: fr.contacts.data.Birthdays.Day): String =
        String.format(java.util.Locale.FRANCE, "%02d/%02d", d.day, d.month) + (d.year?.let { "/$it" } ?: "")

    fun inDays(days: Int): String = when (days) {
        0 -> "Aujourd'hui"
        1 -> "Demain"
        else -> "Dans $days jours"
    }
}
