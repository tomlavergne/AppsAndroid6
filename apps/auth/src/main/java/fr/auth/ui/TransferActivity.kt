package fr.auth.ui

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import fr.auth.data.OtpUri
import fr.auth.databinding.ActivityTransferBinding
import fr.auth.vault.Vault

/**
 * QR codes de transfert : tous les comptes (format de Google Authenticator, lu aussi par Aegis, 2FAS…,
 * plus un QR code par compte Steam ou à période inhabituelle), ou un seul compte ([EXTRA_ID]).
 */
class TransferActivity : AppCompatActivity() {
    private lateinit var b: ActivityTransferBinding
    private var pages: List<Pair<String, String>> = emptyList() // (lien, légende)
    private var index = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        Screen.prepare(this)
        super.onCreate(savedInstanceState)
        b = ActivityTransferBinding.inflate(layoutInflater)
        setContentView(b.root)
        Screen.insets(b.root)
        if (!Vault.unlocked) { finish(); return }
        // Écran à fond : l'autre téléphone lit mieux le QR code.
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b.back.setOnClickListener { finish() }

        val id = intent.getStringExtra(EXTRA_ID)
        if (id != null) {
            val a = Vault.accounts.firstOrNull { it.id == id } ?: run { finish(); return }
            b.heading.text = a.title
            b.explain.text = "Scanne ce QR code avec une autre app de double authentification pour y ajouter ce compte. " +
                "Il contient la clé du compte : ne le montre à personne d'autre."
            pages = listOf(OtpUri.build(a) to a.name)
        } else {
            b.heading.text = "Transfert"
            b.explain.text = "Sur l'autre téléphone, scanne chaque QR code avec l'app de double authentification. " +
                "Ces QR codes contiennent tes clés : ne les montre à personne d'autre."
            val all = Vault.accounts.sortedBy { it.title.lowercase() }
            val batches = OtpUri.migration(all)
            pages = batches.mapIndexed { i, link -> link to "Tous les comptes ordinaires" + if (batches.size > 1) " (lot ${i + 1})" else "" } +
                OtpUri.notInMigration(all).map { OtpUri.build(it) to it.title }
        }
        index = savedInstanceState?.getInt(STATE_INDEX)?.coerceIn(0, pages.size - 1) ?: 0
        b.prev.setOnClickListener { go(index - 1) }
        b.next.setOnClickListener { if (index == pages.size - 1) finish() else go(index + 1) }
        b.nav.visibility = if (pages.size > 1) View.VISIBLE else View.GONE
        b.qr.post { go(index) }
    }

    override fun onResume() {
        super.onResume()
        if (!Vault.unlocked) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_INDEX, index)
    }

    private fun go(i: Int) {
        if (pages.isEmpty()) return
        index = i.coerceIn(0, pages.size - 1)
        val size = b.qr.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        b.qr.setImageBitmap(Qr.draw(pages[index].first, size))
        val caption = pages[index].second
        b.page.text = if (pages.size > 1) "${index + 1} / ${pages.size}" + (if (caption.isNotEmpty()) "\n$caption" else "") else caption
        b.prev.isEnabled = index > 0
        b.next.text = if (index == pages.size - 1) "Terminé" else "Suivant"
    }

    companion object {
        const val EXTRA_ID = "id"
        private const val STATE_INDEX = "index"
    }
}
