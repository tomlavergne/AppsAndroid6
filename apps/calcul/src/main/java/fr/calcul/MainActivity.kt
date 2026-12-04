package fr.calcul

import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fr.calcul.databinding.ActivityMainBinding
import fr.calcul.ui.CalcFragment
import fr.calcul.ui.ConvertFragment
import fr.suite.core.ui.Accent

/** Écran principal : Calcul et Conversion. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val tabs = linkedMapOf(R.id.nav_calc to "calc", R.id.nav_convert to "convert")

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        if (fm.findFragmentByTag("calc") == null) tx.add(R.id.tabs, CalcFragment(), "calc")
        if (fm.findFragmentByTag("convert") == null) tx.add(R.id.tabs, ConvertFragment(), "convert")
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_calc
        b.bottomNav.selectedItemId = start
        showTab(start)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
        if (id == R.id.nav_calc) {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(b.root.windowToken, 0)
        }
    }
}
