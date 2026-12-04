package fr.navigateur.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import fr.navigateur.App
import fr.navigateur.databinding.ActivityListBinding
import fr.suite.core.ui.Accent

/** Base des écrans en liste (onglets, favoris, historique, téléchargements) : en-tête, recherche, liste. */
abstract class ListActivity : AppCompatActivity() {
    protected lateinit var b: ActivityListBinding
    protected val app get() = App.instance

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
    }

    protected fun empty(isEmpty: Boolean, text: String) {
        b.empty.text = text
        b.empty.visibility = if (isEmpty) android.view.View.VISIBLE else android.view.View.GONE
    }
}
