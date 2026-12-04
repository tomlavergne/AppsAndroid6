package fr.calcul.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import fr.calcul.App
import fr.calcul.R
import fr.suite.core.ui.R as UiR
import fr.calcul.data.CalcException
import fr.calcul.data.Engine
import fr.calcul.data.Entry
import fr.calcul.data.Format
import fr.calcul.data.History
import fr.calcul.data.Input
import fr.calcul.databinding.FragmentCalcBinding
import fr.calcul.databinding.ItemHistoryBinding

/** Calculatrice : résultat en direct, %, mémoire, panneau scientifique et historique. */
class CalcFragment : Fragment() {
    private var _b: FragmentCalcBinding? = null
    private val b get() = _b!!
    private val prefs get() = App.instance.prefs

    private var expr = ""
    /** Juste après « = » : un chiffre recommence, un opérateur continue avec le résultat. */
    private var justEvaluated = false
    private var second = false
    private var history: List<Entry> = emptyList()
    private val adapter = HistoryAdapter()

    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showHistory(false)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentCalcBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        expr = savedInstanceState?.getString("expr") ?: prefs.expression
        justEvaluated = savedInstanceState?.getBoolean("evaluated") ?: false
        history = prefs.history

        // Chiffres
        listOf(b.k0, b.k1, b.k2, b.k3, b.k4, b.k5, b.k6, b.k7, b.k8, b.k9).forEachIndexed { d, k ->
            k.key { fresh(); expr = Input.digit(expr, '0' + d) }
        }
        b.kComma.key { fresh(); expr = Input.comma(expr) }
        // Opérateurs
        mapOf(b.kAdd to '+', b.kSub to '−', b.kMul to '×', b.kDiv to '÷', b.kPow to '^').forEach { (k, o) ->
            k.key { justEvaluated = false; expr = Input.operator(expr, o) }
        }
        b.kPercent.key { justEvaluated = false; expr = Input.postfix(expr, '%') }
        b.kFact.key { justEvaluated = false; expr = Input.postfix(expr, '!') }
        b.kSquare.key { justEvaluated = false; expr = Input.postfix(expr, '²') }
        b.kParen.key { justEvaluated = false; expr = Input.paren(expr) }
        b.kOpen.key { fresh(); expr = Input.symbol(expr, '(') }
        b.kClose.key { justEvaluated = false; if (Input.openParens(expr) > 0) expr = Input.symbol(expr, ')') }
        b.kPi.key { fresh(); expr = Input.symbol(expr, 'π') }
        b.kE.key { fresh(); expr = Input.symbol(expr, 'e') }
        b.kSqrt.key { fresh(); expr = Input.symbol(expr, '√') }
        b.kSin.key { fresh(); expr = Input.function(expr, if (second) "asin" else "sin") }
        b.kCos.key { fresh(); expr = Input.function(expr, if (second) "acos" else "cos") }
        b.kTan.key { fresh(); expr = Input.function(expr, if (second) "atan" else "tan") }
        b.kLn.key { fresh(); expr = if (second) Input.symbol(Input.symbol(expr, 'e'), '^') + "(" else Input.function(expr, "ln") }
        b.kLog.key { fresh(); expr = if (second) Input.insertNumber(expr, "10") + "^(" else Input.function(expr, "log") }
        b.kAns.key { lastAnswer()?.let { a -> fresh(); expr = Input.insertNumber(expr, a) } }
        b.kSecond.setOnClickListener { second = !second; tick(it); showSecond() }
        b.kClear.key { expr = ""; justEvaluated = false }
        b.kBack.key { justEvaluated = false; expr = Input.back(expr) }
        b.kBack.setOnLongClickListener { tick(it); expr = ""; justEvaluated = false; render(); true }
        b.kEquals.setOnClickListener { tick(it); equals() }
        // Mémoire
        b.kMc.setOnClickListener { tick(it); prefs.memory = null; render() }
        b.kMr.setOnClickListener { tick(it); prefs.memory?.let { m -> fresh(); expr = Input.insertNumber(expr, Format.plain(m)); render() } }
        b.kMplus.setOnClickListener { tick(it); memoryAdd(1) }
        b.kMminus.setOnClickListener { tick(it); memoryAdd(-1) }
        // Haut de l'écran
        b.kAngle.setOnClickListener { tick(it); prefs.degrees = !prefs.degrees; render() }
        b.sciToggle.visibility = if (landscape) View.GONE else View.VISIBLE
        b.sciToggle.setOnClickListener { prefs.scientific = !prefs.scientific; showScientific() }
        b.historyButton.setOnClickListener { showHistory(b.historyPanel.visibility != View.VISIBLE) }
        b.historyClear.setOnClickListener { history = emptyList(); prefs.history = history; refreshHistory() }
        b.historyList.layoutManager = LinearLayoutManager(requireContext()).apply { reverseLayout = true }
        b.historyList.adapter = adapter
        b.display.setOnLongClickListener { copyPasteMenu(it); true }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)

        showScientific()
        showSecond()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("expr", expr)
        outState.putBoolean("evaluated", justEvaluated)
    }

    override fun onPause() {
        super.onPause()
        prefs.expression = expr
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    // --- Touches ---

    private fun tick(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    private fun MaterialButton.key(action: () -> Unit) = setOnClickListener {
        tick(it)
        action()
        render()
    }

    /** Un nombre ou une fonction juste après « = » : nouveau calcul. */
    private fun fresh() {
        if (justEvaluated) expr = ""
        justEvaluated = false
    }

    private fun lastAnswer(): String? = history.firstOrNull()?.result

    private fun equals() {
        if (expr.isEmpty()) return
        try {
            val v = Engine.eval(expr, prefs.degrees)
            val plain = Format.plain(v)
            if (expr != plain) {
                history = History.add(history, Entry(expr, plain, System.currentTimeMillis()))
                prefs.history = history
                refreshHistory()
            }
            expr = plain
            justEvaluated = true
            render()
        } catch (e: CalcException) {
            render()
            showError(e.message ?: "Erreur")
        }
    }

    private fun currentValue(): Double? = runCatching { Engine.eval(Engine.trimIncomplete(expr), prefs.degrees) }.getOrNull()

    private fun memoryAdd(sign: Int) {
        val v = currentValue() ?: return toast("Rien à mettre en mémoire")
        prefs.memory = (prefs.memory ?: 0.0) + sign * v
        justEvaluated = true
        render()
    }

    // --- Affichage ---

    private fun color(attr: Int) = MaterialColors.getColor(b.root, attr)

    private fun render() {
        val shown = SpannableStringBuilder()
        if (expr.isEmpty()) {
            shown.append("0")
            shown.setSpan(ForegroundColorSpan(requireContext().getColor(UiR.color.muted)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            // Expression très longue : seule la fin tient à l'écran.
            val text = Format.expression(expr).let { if (it.length > 90) "…" + it.takeLast(89) else it }
            shown.append(text)
            val open = Input.openParens(expr)
            if (open > 0) {
                val start = shown.length
                shown.append(")".repeat(open))
                shown.setSpan(ForegroundColorSpan(requireContext().getColor(UiR.color.muted)), start, shown.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        b.expression.text = shown
        b.result.setTextColor(requireContext().getColor(UiR.color.muted))
        b.result.text = if (justEvaluated) "" else Engine.preview(expr, prefs.degrees)?.let { "= " + Format.number(it) } ?: ""
        b.kAngle.text = if (prefs.degrees) "DEG" else "RAD"
        b.kAngle.contentDescription = if (prefs.degrees) "Angles en degrés (toucher pour radians)" else "Angles en radians (toucher pour degrés)"
        val m = prefs.memory
        b.memory.text = if (m != null) "M" else ""
        b.memory.contentDescription = m?.let { "Mémoire : " + Format.number(it) }
        b.kMr.isEnabled = m != null
        b.kMc.isEnabled = m != null
        b.kAns.isEnabled = history.isNotEmpty()
    }

    private fun showError(message: String) {
        b.result.setTextColor(color(androidx.appcompat.R.attr.colorError))
        b.result.text = message
    }

    private fun showSecond() {
        b.kSecond.setTextColor(if (second) color(androidx.appcompat.R.attr.colorPrimary) else requireContext().getColor(UiR.color.on_bg))
        b.kSin.text = if (second) "sin⁻¹" else "sin"
        b.kCos.text = if (second) "cos⁻¹" else "cos"
        b.kTan.text = if (second) "tan⁻¹" else "tan"
        b.kLn.text = if (second) "eˣ" else "ln"
        b.kLog.text = if (second) "10ˣ" else "log"
    }

    private fun showScientific() {
        val on = landscape || prefs.scientific
        b.sci.visibility = if (on) View.VISIBLE else View.GONE
        // Le bouton propose l'autre mode.
        b.sciToggle.text = if (on) "Classique" else "Scientifique"
    }

    /** L'historique prend toute la hauteur : le clavier se replie, et revient à la fermeture. */
    private fun showHistory(show: Boolean) {
        b.historyPanel.visibility = if (show) View.VISIBLE else View.GONE
        val pad = if (show) View.GONE else View.VISIBLE
        b.memRow.visibility = pad
        b.keys.visibility = pad
        b.sciToggle.visibility = if (show || landscape) View.GONE else View.VISIBLE
        if (show) b.sci.visibility = View.GONE else showScientific()
        back.isEnabled = show
        if (show) refreshHistory()
    }

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    private fun refreshHistory() {
        adapter.notifyDataSetChanged()
        b.historyEmpty.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE
        b.historyClear.isEnabled = history.isNotEmpty()
    }

    // --- Copier, coller ---

    private val clipboard get() = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun copy(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("Résultat", text))
        toast("Copié : $text")
    }

    private fun copyPasteMenu(anchor: View) {
        PopupMenu(requireContext(), anchor, android.view.Gravity.END).apply {
            menu.add(0, 1, 0, "Copier")
            menu.add(0, 2, 1, "Coller")
            setOnMenuItemClickListener {
                if (it.itemId == 1) {
                    val v = currentValue()
                    if (v != null) copy(Format.plain(v)) else toast("Rien à copier")
                } else {
                    val text = clipboard.primaryClip?.takeIf { c -> c.itemCount > 0 }?.getItemAt(0)?.coerceToText(requireContext())?.toString()
                    val v = text?.let { t -> Format.parse(t) }
                    if (v == null) toast("Le presse-papiers ne contient pas de nombre") else {
                        fresh(); expr = Input.insertNumber(expr, Format.plain(v)); render()
                    }
                }
                true
            }
        }.show()
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()

    // --- Historique ---

    private inner class HistoryAdapter : RecyclerView.Adapter<HistoryHolder>() {
        override fun getItemCount() = history.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            HistoryHolder(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: HistoryHolder, position: Int) {
            val e = history[position]
            h.b.expr.text = Format.expression(e.expr) + " ="
            h.b.value.text = Format.expression(e.result)
            h.b.root.setOnClickListener {
                fresh()
                expr = Input.insertNumber(expr, e.result)
                showHistory(false)
                render()
            }
            h.b.root.setOnLongClickListener { copy(e.result); true }
        }
    }

    private class HistoryHolder(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)
}
