package fr.photo.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.text.method.LinkMovementMethod
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import fr.photo.data.QrContent

/** Fiche d'un QR code lu : son contenu, et ce qu'on peut en faire. */
object QrSheet {
    fun show(a: AppCompatActivity, c: QrContent, dismissed: () -> Unit) {
        val dp = a.resources.displayMetrics.density
        val sheet = BottomSheetDialog(a)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt())
        }
        box.addView(TextView(a).apply {
            text = c.title
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
        })
        box.addView(TextView(a).apply {
            text = describe(c)
            setTextIsSelectable(true)
            movementMethod = LinkMovementMethod.getInstance()
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
            setPadding(0, (8 * dp).toInt(), 0, (16 * dp).toInt())
            maxLines = 12
        })
        fun button(label: String, primary: Boolean = false, action: () -> Unit) {
            val btn = if (primary) MaterialButton(a) else MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            btn.text = label
            btn.setOnClickListener { action(); sheet.dismiss() }
            box.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fun open(i: Intent) {
            if (runCatching { a.startActivity(i) }.isFailure) Toast.makeText(a, "Aucune app ne sait l'ouvrir", Toast.LENGTH_SHORT).show()
        }
        when (c) {
            is QrContent.Url -> button("Ouvrir le lien", true) { open(Intent(Intent.ACTION_VIEW, Uri.parse(c.url))) }
            is QrContent.Wifi -> {
                button("Se connecter", true) { joinWifi(a, c) }
                if (c.password.isNotEmpty()) button("Copier le mot de passe") { copy(a, c.password, "Mot de passe copié") }
            }
            is QrContent.Phone -> button("Appeler", true) { open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", c.number, null))) }
            is QrContent.Sms -> button("Écrire le SMS", true) {
                open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", c.number, null)).putExtra("sms_body", c.body))
            }
            is QrContent.Email -> button("Écrire l'e-mail", true) {
                open(
                    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(c.to)))
                        .putExtra(Intent.EXTRA_EMAIL, arrayOf(c.to))
                        .putExtra(Intent.EXTRA_SUBJECT, c.subject)
                        .putExtra(Intent.EXTRA_TEXT, c.body),
                )
            }
            is QrContent.Geo -> button("Voir sur la carte", true) {
                val label = c.query.ifEmpty { "Lieu du QR code" }
                open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${c.lat},${c.lon}?q=${c.lat},${c.lon}(${Uri.encode(label)})")))
            }
            is QrContent.Contact -> button("Ajouter aux contacts", true) {
                val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.NAME, c.name)
                    .putExtra(ContactsContract.Intents.Insert.COMPANY, c.org)
                c.phones.getOrNull(0)?.let { i.putExtra(ContactsContract.Intents.Insert.PHONE, it) }
                c.phones.getOrNull(1)?.let { i.putExtra(ContactsContract.Intents.Insert.SECONDARY_PHONE, it) }
                c.emails.getOrNull(0)?.let { i.putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
                open(i)
            }
            is QrContent.Text -> {}
        }
        button("Copier") { copy(a, if (c is QrContent.Url) c.url else c.raw, "Copié") }
        button("Partager") {
            open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, c.raw), null))
        }
        sheet.setContentView(box)
        sheet.setOnDismissListener { dismissed() }
        sheet.show()
    }

    private fun describe(c: QrContent): String = when (c) {
        is QrContent.Url -> c.url
        is QrContent.Wifi -> buildString {
            append("Réseau : ").append(c.ssid)
            append("\nSécurité : ").append(when (c.security) { QrContent.Wifi.Security.OPEN -> "aucune"; QrContent.Wifi.Security.WEP -> "WEP"; QrContent.Wifi.Security.WPA -> "WPA" })
            if (c.password.isNotEmpty()) append("\nMot de passe : ").append(c.password)
            if (c.hidden) append("\nRéseau masqué")
        }
        is QrContent.Phone -> c.number
        is QrContent.Sms -> c.number + if (c.body.isNotEmpty()) "\n« ${c.body} »" else ""
        is QrContent.Email -> listOf(c.to, c.subject, c.body).filter { it.isNotEmpty() }.joinToString("\n")
        is QrContent.Geo -> (if (c.query.isNotEmpty()) c.query + "\n" else "") + "${c.lat}, ${c.lon}"
        is QrContent.Contact -> (listOf(c.name, c.org) + c.phones + c.emails).filter { it.isNotEmpty() }.joinToString("\n")
        is QrContent.Text -> c.raw
    }

    private fun copy(ctx: Context, text: String, done: String) {
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("QR code", text))
        Toast.makeText(ctx, done, Toast.LENGTH_SHORT).show()
    }

    /**
     * Android 11+ : Android propose d'ajouter le réseau (l'utilisateur confirme).
     * Android 10 : on copie le mot de passe et on ouvre la liste des réseaux.
     * Avant : on ajoute le réseau et on s'y connecte.
     */
    private fun joinWifi(a: AppCompatActivity, w: QrContent.Wifi) {
        if (Build.VERSION.SDK_INT >= 30 && w.security != QrContent.Wifi.Security.WEP) {
            val s = WifiNetworkSuggestion.Builder().setSsid(w.ssid).setIsHiddenSsid(w.hidden)
            if (w.security == QrContent.Wifi.Security.WPA) s.setWpa2Passphrase(w.password)
            val i = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(runCatching { s.build() }.getOrNull() ?: return manual(a, w)))
            if (runCatching { a.startActivity(i) }.isSuccess) return
        }
        if (Build.VERSION.SDK_INT >= 29) return manual(a, w)
        legacyJoin(a, w)
    }

    private fun manual(a: AppCompatActivity, w: QrContent.Wifi) {
        if (w.password.isNotEmpty()) copy(a, w.password, "Mot de passe copié : choisis « ${w.ssid} » et colle-le.")
        val panel = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
        runCatching { a.startActivity(panel) }.onFailure { runCatching { a.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
    }

    @Suppress("DEPRECATION") // WifiConfiguration : la seule voie avant Android 10
    private fun legacyJoin(a: AppCompatActivity, w: QrContent.Wifi) {
        val wm = a.applicationContext.getSystemService(WifiManager::class.java) ?: return manual(a, w)
        val conf = WifiConfiguration().apply {
            SSID = "\"${w.ssid}\""
            hiddenSSID = w.hidden
            when (w.security) {
                QrContent.Wifi.Security.WPA -> preSharedKey = "\"${w.password}\""
                QrContent.Wifi.Security.WEP -> {
                    val hex = w.password.length in setOf(10, 26, 58) && w.password.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
                    wepKeys[0] = if (hex) w.password else "\"${w.password}\""
                    wepTxKeyIndex = 0
                    allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN)
                    allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED)
                }
                QrContent.Wifi.Security.OPEN -> allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
            }
        }
        val ok = runCatching {
            if (!wm.isWifiEnabled) wm.isWifiEnabled = true
            val id = wm.addNetwork(conf)
            id != -1 && wm.enableNetwork(id, true)
        }.getOrDefault(false)
        if (ok) Toast.makeText(a, "Connexion à « ${w.ssid} »…", Toast.LENGTH_LONG).show() else manual(a, w)
    }
}
