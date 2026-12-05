package fr.lampe.ui

import android.app.Activity
import android.os.Bundle
import fr.lampe.data.LightService
import fr.lampe.data.Torch

/** Raccourci de l'icône : allume ou éteint sans rien afficher. */
class ToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Torch.id(this) != null) LightService.toggle(this)
        else startActivity(android.content.Intent(this, ScreenActivity::class.java))
        finish()
    }
}
