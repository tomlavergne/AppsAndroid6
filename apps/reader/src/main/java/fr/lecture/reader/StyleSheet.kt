package fr.lecture.reader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import fr.lecture.App
import fr.lecture.R
import fr.lecture.databinding.SheetStyleBinding

/** Panneau « Affichage » du lecteur : thème, pages/défilement, taille, interligne, marges, police. */
class StyleSheet : BottomSheetDialogFragment() {
    private var _b: SheetStyleBinding? = null
    private val b get() = _b!!
    private val prefs get() = App.instance.prefs
    private val reader get() = requireActivity() as ReaderActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = SheetStyleBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val themeIds = listOf(R.id.themeDark, R.id.themeLight, R.id.themeSystem)
        b.theme.check(themeIds.getOrElse(prefs.theme) { R.id.themeDark })
        b.theme.addOnButtonCheckedListener { _, id, checked ->
            val i = themeIds.indexOf(id)
            if (checked && i != prefs.theme) {
                prefs.theme = i
                dismiss()
                prefs.applyTheme() // recrée le lecteur, qui reprend à la même page
            }
        }

        b.mode.check(if (prefs.paged) R.id.modePaged else R.id.modeScroll)
        b.mode.addOnButtonCheckedListener { _, id, checked ->
            if (checked && (id == R.id.modePaged) != prefs.paged) {
                prefs.paged = id == R.id.modePaged
                reader.restyle()
            }
        }

        slider(b.size, prefs.textZoom, { "Taille du texte : $it %" }) { prefs.textZoom = it }
        slider(b.line, prefs.lineHeight, { "Interligne : ${it / 10},${it % 10}" }) { prefs.lineHeight = it }
        slider(b.margin, prefs.margin, { "Marges : $it" }) { prefs.margin = it }

        Fonts.all.forEach { (key, label) ->
            b.fonts.addView((layoutInflater.inflate(R.layout.chip_choice, b.fonts, false) as Chip).apply {
                text = label
                isCheckable = true
                isChecked = key == prefs.font
                setOnCheckedChangeListener { _, on ->
                    if (on && prefs.font != key) {
                        prefs.font = key
                        reader.restyle()
                    }
                }
            })
        }

        b.justify.isChecked = prefs.justify
        b.justify.setOnCheckedChangeListener { _, on ->
            prefs.justify = on
            reader.restyle()
        }
    }

    override fun onStart() {
        super.onStart()
        // Tout le panneau d'un coup, même sur un petit écran
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    /** Curseur : l'étiquette suit le doigt, la page n'est repaginée qu'au relâchement (téléphone modeste). */
    private fun slider(s: Slider, value: Int, label: (Int) -> String, save: (Int) -> Unit) {
        val v = (value.coerceIn(s.valueFrom.toInt(), s.valueTo.toInt()) - s.valueFrom.toInt()).let {
            s.valueFrom.toInt() + it / s.stepSize.toInt() * s.stepSize.toInt()
        }
        s.value = v.toFloat()
        val text = when (s) {
            b.size -> b.sizeLabel
            b.line -> b.lineLabel
            else -> b.marginLabel
        }
        text.text = label(v)
        s.addOnChangeListener { _, x, _ -> text.text = label(x.toInt()) }
        s.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                save(slider.value.toInt())
                reader.restyle()
            }
        })
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
