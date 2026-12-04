package fr.notes.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Texte partagé depuis une autre app : ouvre une nouvelle note préremplie (gardée dès qu'on la quitte). */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
        if (text.isNotEmpty() || subject.isNotEmpty()) {
            startActivity(
                Intent(this, EditActivity::class.java)
                    .putExtra(EditActivity.EXTRA_TITLE, subject.takeIf { it != text }.orEmpty())
                    .putExtra(EditActivity.EXTRA_TEXT, text)
                    .putExtra(EditActivity.EXTRA_SAVE_NOW, true),
            )
        }
        finish()
    }
}
