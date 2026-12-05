package fr.outils.ui

import android.content.Intent
import android.os.Bundle
import android.widget.GridLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import fr.outils.App
import fr.outils.R
import fr.outils.databinding.ActivityHomeBinding
import fr.outils.databinding.ItemTileBinding
import fr.suite.core.ui.Accent

/** Accueil : une tuile par outil. */
class HomeActivity : AppCompatActivity() {
    private lateinit var b: ActivityHomeBinding

    private data class Tool(val icon: Int, val name: String, val desc: String, val cls: Class<*>)

    private val tools = listOf(
        Tool(R.drawable.ic_compass, "Boussole", "Cap et nord vrai", CompassActivity::class.java),
        Tool(R.drawable.ic_level, "Niveau", "À plat ou debout", LevelActivity::class.java),
        Tool(R.drawable.ic_magnifier, "Loupe", "Zoom, lampe, image figée", MagnifierActivity::class.java),
        Tool(R.drawable.ic_sound, "Sonomètre", "Niveau sonore en dB", SoundActivity::class.java),
        Tool(R.drawable.ic_ruler, "Règle", "Centimètres et pouces", RulerActivity::class.java),
        Tool(R.drawable.ic_protractor, "Rapporteur", "Angles et pentes", ProtractorActivity::class.java),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        for (t in tools) {
            val tile = ItemTileBinding.inflate(layoutInflater, b.grid, false)
            tile.icon.setImageResource(t.icon)
            tile.name.text = t.name
            tile.desc.text = t.desc
            tile.root.setOnClickListener { startActivity(Intent(this, t.cls)) }
            val lp = GridLayout.LayoutParams(tile.root.layoutParams as android.view.ViewGroup.MarginLayoutParams)
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            lp.rowSpec = GridLayout.spec(GridLayout.UNDEFINED, GridLayout.FILL)
            lp.width = 0
            b.grid.addView(tile.root, lp)
        }
    }
}
