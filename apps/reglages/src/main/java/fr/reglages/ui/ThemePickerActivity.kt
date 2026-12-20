package fr.reglages.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.reglages.App
import fr.reglages.R
import fr.reglages.data.SystemTheme
import fr.suite.core.ui.Accent
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.ThemeMode
import kotlin.concurrent.thread

/**
 * Choix du thème depuis la tuile « Thème » du volet (Android épuré) : sombre ou clair et couleur
 * d'accent, pour la suite et pour tout le téléphone. Fenêtre flottante au-dessus de l'écran courant.
 */
class ThemePickerActivity : AppCompatActivity() {
    private val store get() = App.instance.theme
    private var dark = true
    private var accent = SuiteTheme.DEFAULT_ACCENT
    private lateinit var swatches: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(store.values.accent).style, true)
        super.onCreate(savedInstanceState)
        // Le volet reste ouvert quand il lance une activité : on le referme.
        @Suppress("DEPRECATION")
        sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)

        dark = store.isDark()
        accent = store.values.accent
        val dp = resources.displayMetrics.density
        val pad = (24 * dp).toInt()

        val modes = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            listOf(R.id.mode_dark to "Sombre", R.id.mode_light to "Clair").forEach { (id, text) ->
                addView(
                    MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        this.id = id
                        this.text = text
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            check(if (dark) R.id.mode_dark else R.id.mode_light)
            addOnButtonCheckedListener { _, id, checked ->
                if (!checked) return@addOnButtonCheckedListener
                dark = id == R.id.mode_dark
                drawSwatches()
            }
        }
        swatches = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val note = TextView(this).apply {
            text = "L'interface du téléphone redémarre pour appliquer le thème (une vingtaine de secondes)."
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, (16 * dp).toInt(), 0, 0)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * dp).toInt(), pad, 0)
            addView(modes, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(swatches)
            if (SystemTheme.available()) addView(note)
        }
        drawSwatches()

        MaterialAlertDialogBuilder(this)
            .setTitle("Thème")
            .setView(content)
            .setPositiveButton("Appliquer") { _, _ -> applyChoice() }
            .setNegativeButton("Annuler", null)
            .setOnDismissListener { if (!applying) finish() }
            .show()
    }

    private var applying = false

    /** Pastilles des 8 couleurs, dans la teinte du mode choisi (4 par rangée). */
    private fun drawSwatches() {
        val dp = resources.displayMetrics.density
        val cfg = Configuration(resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
        val tinted = createConfigurationContext(cfg)
        val ring = MaterialColors.getColor(swatches, com.google.android.material.R.attr.colorOnSurface)
        swatches.removeAllViews()
        Accent.all.chunked(4).forEach { row ->
            val line = LinearLayout(this).apply { setPadding(0, (16 * dp).toInt(), 0, 0) }
            row.forEach { a ->
                val size = (44 * dp).toInt()
                val dot = ImageView(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(tinted.getColor(a.color))
                        // Contour discret pour les pastilles proches du fond ; marqué pour la choisie.
                        if (a.key == accent) setStroke((3 * dp).toInt(), ring)
                        else setStroke((1 * dp).toInt(), ring and 0x33FFFFFF)
                    }
                    contentDescription = a.label + if (a.key == accent) ", choisie" else ""
                    setOnClickListener {
                        accent = a.key
                        drawSwatches()
                    }
                }
                val cell = FrameLayout(this).apply {
                    addView(dot, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                }
                line.addView(cell, LinearLayout.LayoutParams(0, (52 * dp).toInt(), 1f))
            }
            swatches.addView(line)
        }
        swatches.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun applyChoice() {
        val mode = (if (dark) ThemeMode.DARK else ThemeMode.LIGHT).ordinal
        val changed = mode != store.values.mode || accent != store.values.accent
        if (mode != store.values.mode) store.setMode(mode)
        if (accent != store.values.accent) store.setAccent(accent)
        if (!changed || !SystemTheme.available()) return finish()
        applying = true
        Toast.makeText(this, "Application du thème…", Toast.LENGTH_SHORT).show()
        val d = dark
        val a = accent
        thread {
            val ok = SystemTheme.apply(d, a)
            // Si tout va bien, l'interface redémarre et ce processus avec elle.
            runOnUiThread {
                if (!ok) Toast.makeText(this, "Thème de la suite changé ; celui du téléphone n'a pas pu l'être.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}
