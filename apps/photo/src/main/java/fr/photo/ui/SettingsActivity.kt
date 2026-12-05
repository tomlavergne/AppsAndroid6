package fr.photo.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import fr.photo.App
import fr.photo.R
import fr.photo.data.Ratio
import fr.photo.databinding.ActivitySettingsBinding
import fr.suite.core.ui.Accent

/** Format et qualité des photos, définition des vidéos, son, boutons de volume. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var b: ActivitySettingsBinding
    private val prefs get() = App.instance.prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        render()
    }

    private fun render() {
        b.list.removeAllViews()
        header("Photos")
        choice("Format", listOf("4:3 (recommandé)", "16:9", "Carré"), Ratio.entries.indexOf(prefs.ratio)) { prefs.ratio = Ratio.entries[it] }
        choice(
            "Qualité", listOf("Maximale", "Standard (plus rapide, fichiers plus légers)"),
            if (prefs.maxQuality) 0 else 1,
        ) { prefs.maxQuality = it == 0 }
        header("Vidéos")
        val heights = listOf(720, 1080, 0)
        choice(
            "Définition", listOf("720p (HD, fichiers légers)", "1080p (Full HD)", "La meilleure disponible"),
            heights.indexOf(prefs.videoHeight).coerceAtLeast(0),
        ) { prefs.videoHeight = heights[it] }
        header("Prise de vue")
        toggle("Son du déclencheur", "Certains pays l'imposent : il reste alors actif.", prefs.sound) { prefs.sound = it }
        toggle("Boutons de volume", "Ils déclenchent la photo ou la vidéo.", prefs.volumeKeys) { prefs.volumeKeys = it }
        note("Aucune position n'est enregistrée dans les photos.")
    }

    private val dp get() = resources.displayMetrics.density

    private fun header(text: String) {
        b.list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
            setPadding((20 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        })
    }

    private fun row(title: String, value: String): LinearLayout {
        val row = LinearLayout(this, null, 0, R.style.L_Row)
        row.addView(TextView(this).apply { text = title; setTextAppearance(R.style.L_Primary) })
        row.addView(TextView(this).apply { text = value; setTextAppearance(R.style.L_Secondary) })
        b.list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun choice(title: String, options: List<String>, current: Int, set: (Int) -> Unit) {
        row(title, options[current]).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(options.toTypedArray(), current) { d, which -> set(which); d.dismiss(); render() }
                .setNegativeButton("Annuler", null)
                .show()
        }
    }

    private fun toggle(title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) {
        val row = LinearLayout(this, null, 0, R.style.L_Row).apply { orientation = LinearLayout.HORIZONTAL }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title; setTextAppearance(R.style.L_Primary) })
        texts.addView(TextView(this).apply { text = sub; setTextAppearance(R.style.L_Secondary) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = MaterialSwitch(this).apply { isChecked = on; contentDescription = title; gravity = Gravity.CENTER_VERTICAL }
        sw.setOnCheckedChangeListener { _, v -> set(v) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        b.list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun note(text: String) {
        b.list.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(R.style.L_Secondary)
            setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        })
    }
}
