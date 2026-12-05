package fr.outils.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import fr.outils.data.Ruler

/** Règle à l'écran : centimètres et pouces ; deux traits mobiles ; étalonnage avec une carte bancaire. */
class RulerActivity : ToolActivity() {
    private val ruler by lazy { RulerView(this) }
    private val baseDpi get() = resources.displayMetrics.ydpi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Règle"
        ruler.pxPerMm = Ruler.pxPerMm(baseDpi, prefs.rulerScale)
        ruler.onMeasure = { mm -> b.title.text = "${Ruler.cm(mm)} · ${Ruler.inches(mm)}" }
        content(ruler)
        b.menu.visibility = View.VISIBLE
        b.menu.setOnClickListener { v ->
            val m = PopupMenu(this, v)
            m.menu.add(0, 1, 0, "Étalonner avec une carte")
            m.menu.add(0, 2, 1, "Effacer l'étalonnage")
            m.setOnMenuItemClickListener {
                if (it.itemId == 1) calibrate() else { prefs.rulerScale = 1f; ruler.pxPerMm = Ruler.pxPerMm(baseDpi) }
                true
            }
            m.show()
        }
        footerText("Pose l'objet contre le haut de la règle et déplace les traits.")
    }

    /** Une carte bancaire (85,60 mm) posée en long : ajuster pour que les deux traits rouges touchent ses bords. */
    private fun calibrate() {
        ruler.calibrating = true
        b.footer.removeAllViews()
        footerText("Pose une carte bancaire en long, son bord contre le haut de l'écran. Ajuste jusqu'à ce que le trait rouge touche son autre bord.")
        val slider = Slider(this).apply {
            valueFrom = 0.8f; valueTo = 1.25f; stepSize = 0f
            value = prefs.rulerScale.coerceIn(0.8f, 1.25f)
            addOnChangeListener { _, v, _ -> ruler.pxPerMm = Ruler.pxPerMm(baseDpi, v) }
        }
        b.footer.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cancel = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Annuler"
            setOnClickListener { ruler.pxPerMm = Ruler.pxPerMm(baseDpi, prefs.rulerScale); done() }
        }
        val ok = MaterialButton(this).apply {
            text = "Enregistrer"
            setOnClickListener { prefs.rulerScale = slider.value; done() }
        }
        val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
        row.addView(cancel, lp()); row.addView(ok, lp())
        b.footer.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun done() {
        ruler.calibrating = false
        b.footer.removeAllViews()
        footerText("Pose l'objet contre le haut de la règle et déplace les traits.")
    }
}
