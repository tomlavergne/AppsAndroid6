package fr.galerie.ui

import android.os.Bundle
import android.view.View
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import fr.galerie.App
import fr.galerie.data.TrashOp
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Base des écrans : couleur de la suite, confirmations d'Android (corbeille 11+) et messages. */
open class BaseActivity : AppCompatActivity() {
    protected val app get() = App.instance
    private var pending: ((Boolean) -> Unit)? = null

    private val ask = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        pending?.invoke(r.resultCode == RESULT_OK)
        pending = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
    }

    /** Marges des barres système appliquées à [root]. */
    protected fun fitSystemBars(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /**
     * Lance une opération de corbeille hors du fil principal ; si Android doit la confirmer (11+),
     * affiche sa demande. [done] reçoit true si elle a eu lieu. La bibliothèque est rechargée.
     */
    fun perform(op: suspend () -> TrashOp, done: (Boolean) -> Unit = {}) {
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { op() }.getOrNull() }
            when (r) {
                null -> { snack("Opération impossible"); done(false) }
                is TrashOp.Done -> { app.reload(); done(r.count > 0) }
                is TrashOp.Ask -> {
                    pending = { ok -> app.reload(); done(ok) }
                    runCatching { ask.launch(IntentSenderRequest.Builder(r.sender).build()) }
                        .onFailure { pending = null; snack("Opération impossible"); done(false) }
                }
            }
        }
    }

    open fun snackAnchor(): View? = null

    fun snack(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val s = Snackbar.make(findViewById(android.R.id.content), text, Snackbar.LENGTH_LONG)
        snackAnchor()?.let { s.setAnchorView(it) }
        if (action != null && onAction != null) s.setAction(action) { onAction() }
        s.show()
    }
}
