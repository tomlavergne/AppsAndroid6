package fr.mail.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Retour du navigateur après la connexion Google ou Microsoft : transmet le code à l'écran du compte. */
class OAuthActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        val out = Intent(this, AccountActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (uri != null) {
            uri.getQueryParameter("code")?.let { out.putExtra("code", it) }
            uri.getQueryParameter("state")?.let { out.putExtra("state", it) }
            (uri.getQueryParameter("error") ?: if (uri.getQueryParameter("code") == null) "sans code" else null)?.let { out.putExtra("error", it) }
        }
        startActivity(out)
        finish()
    }
}
