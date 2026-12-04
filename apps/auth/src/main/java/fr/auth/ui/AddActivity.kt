package fr.auth.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import fr.auth.App
import fr.auth.R
import fr.auth.data.Account
import fr.auth.data.Algo
import fr.auth.data.Backup
import fr.auth.data.Kind
import fr.auth.data.Otp
import fr.auth.data.OtpUri
import fr.auth.databinding.ActivityAddBinding
import fr.auth.vault.Vault

/** Saisie d'un compte à la main (clé affichée par le site sous son QR code). */
class AddActivity : AppCompatActivity() {
    private lateinit var b: ActivityAddBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        Screen.prepare(this)
        super.onCreate(savedInstanceState)
        b = ActivityAddBinding.inflate(layoutInflater)
        setContentView(b.root)
        Screen.insets(b.root)
        b.back.setOnClickListener { finish() }
        b.advancedToggle.setOnClickListener {
            b.advanced.visibility = if (b.advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        b.kind.addOnButtonCheckedListener { _, _, _ -> steamChanged() }
        b.secret.doAfterTextChanged { b.secretBox.error = null }
        b.issuer.doAfterTextChanged { b.issuerBox.error = null }
        b.save.setOnClickListener { save() }
        steamChanged()
    }

    override fun onResume() {
        super.onResume()
        // Coffre refermé (app restée longtemps en arrière-plan) : retour à la liste, qui le rouvrira.
        if (!Vault.unlocked) finish()
    }

    private fun steam() = b.kind.checkedButtonId == R.id.kindSteam

    private fun steamChanged() {
        val s = steam()
        b.advancedToggle.visibility = if (s) View.GONE else View.VISIBLE
        if (s) b.advanced.visibility = View.GONE
    }

    private fun save() {
        val issuer = b.issuer.text.toString().trim()
        val name = b.name.text.toString().trim()
        val secret = Otp.base32(b.secret.text.toString())
        when {
            issuer.isEmpty() && name.isEmpty() -> { b.issuerBox.error = "Donne au moins le nom du service"; return }
            b.secret.text.isNullOrBlank() -> { b.secretBox.error = "Recopie la clé donnée par le site"; return }
            secret == null -> { b.secretBox.error = "Clé invalide : seulement des lettres A à Z et des chiffres 2 à 7"; return }
            secret.size < 10 -> { b.secretBox.error = "Clé trop courte : vérifie qu'elle est complète"; return }
        }
        if (!Vault.unlocked) { finish(); return }
        val s = steam()
        val a = Account(
            id = OtpUri.newId(), issuer = issuer, name = name, secret = secret!!,
            kind = if (s) Kind.STEAM else Kind.TOTP,
            algo = if (s) Algo.SHA1 else when (b.algo.checkedButtonId) { R.id.algo256 -> Algo.SHA256; R.id.algo512 -> Algo.SHA512; else -> Algo.SHA1 },
            digits = if (s) 5 else if (b.digits.checkedButtonId == R.id.digits8) 8 else 6,
            period = if (!s && b.period.checkedButtonId == R.id.period60) 60 else 30,
            created = System.currentTimeMillis(),
        )
        val (merged, added) = Backup.merge(Vault.accounts, listOf(a))
        if (added == 0) { b.secretBox.error = "Ce compte est déjà dans la liste"; return }
        Vault.replace(this, merged)
        App.instance.prefs.lastChange = System.currentTimeMillis()
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TITLE, a.title))
        finish()
    }

    companion object {
        const val EXTRA_TITLE = "title"
    }
}
