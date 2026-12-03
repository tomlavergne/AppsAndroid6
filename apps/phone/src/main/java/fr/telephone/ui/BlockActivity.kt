package fr.telephone.ui

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.telephone.App
import fr.telephone.data.Blocklist
import fr.telephone.data.DefaultApp
import fr.telephone.data.Phone
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bloquer ou débloquer les numéros d'un contact à la demande de l'app Contacts : la liste bloquée
 * n'est modifiable que par l'app de téléphone par défaut. Toujours avec confirmation.
 */
class BlockActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val numbers = intent.getStringArrayListExtra(EXTRA_NUMBERS).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val name = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() } ?: numbers.firstOrNull()?.let { Phone.display(it) }.orEmpty()
        if (numbers.isEmpty()) { finish(); return }
        if (Build.VERSION.SDK_INT >= 24 && !DefaultApp.isDefault(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Blocage impossible")
                .setMessage("Téléphone doit être l'app d'appel par défaut pour gérer les numéros bloqués.")
                .setPositiveButton("OK", null)
                .setOnDismissListener { finish() }
                .show()
            return
        }
        val ctx = applicationContext
        lifecycleScope.launch {
            val blocked = withContext(Dispatchers.IO) { numbers.all { Blocklist.isBlocked(ctx, it) } }
            val list = numbers.joinToString("\n") { "• " + Phone.display(it) }
            MaterialAlertDialogBuilder(this@BlockActivity)
                .setTitle(if (blocked) "Débloquer $name ?" else "Bloquer $name ?")
                .setMessage(if (blocked) "Ses appels sonneront à nouveau.\n\n$list" else "Ses appels seront rejetés sans sonner, et restent visibles dans Récents.\n\n$list")
                .setNegativeButton("Annuler", null)
                .setPositiveButton(if (blocked) "Débloquer" else "Bloquer") { _, _ ->
                    App.instance.scope.launch {
                        if (blocked) Blocklist.list(ctx).filter { e -> numbers.any { Phone.same(it, e.number) } }.forEach { Blocklist.unblock(ctx, it) }
                        else numbers.forEach { Blocklist.block(ctx, it) }
                        withContext(Dispatchers.Main) { Toast.makeText(ctx, if (blocked) "Débloqué" else "Bloqué", Toast.LENGTH_SHORT).show() }
                    }
                }
                .setOnDismissListener { finish() }
                .show()
        }
    }

    companion object {
        const val EXTRA_NUMBERS = "numbers"
        const val EXTRA_NAME = "name"
    }
}
