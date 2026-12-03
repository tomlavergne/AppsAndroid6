package fr.telephone.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import fr.telephone.App
import fr.telephone.MainActivity
import fr.telephone.R
import fr.suite.core.ui.R as CoreR
import fr.telephone.call.Dialer
import fr.telephone.data.CallLogRepo
import fr.telephone.data.ContactEntry
import fr.telephone.data.DefaultApp
import fr.telephone.data.Phone
import fr.telephone.data.T9
import fr.telephone.databinding.ItemContactBinding
import fr.telephone.databinding.SheetDialpadBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Clavier : touches avec lettres, suggestions T9 (contacts et journal), gros bouton Appeler. */
class DialpadSheet : BottomSheetDialogFragment() {
    private var _b: SheetDialpadBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private var tones: ToneGenerator? = null

    private class Suggestion(val name: String?, val number: String, val key: String, val photo: String?)

    private var contacts: List<ContactEntry> = emptyList()
    private var recent: List<String> = emptyList()
    private val adapter = Adapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = SheetDialpadBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        b.number.showSoftInputOnFocus = false
        if (savedInstanceState == null) b.number.setText(arguments?.getString(ARG_NUMBER).orEmpty())
        b.suggestions.layoutManager = LinearLayoutManager(ctx)
        b.suggestions.adapter = adapter
        Keypad.build(b.keypad, ctx.getColor(CoreR.color.on_bg), ctx.getColor(CoreR.color.muted), onKey = { type(it) }, onLong = { longKey(it) })
        b.backspace.setOnClickListener {
            val t = b.number.text
            val end = b.number.selectionEnd.takeIf { it > 0 } ?: t.length
            if (end > 0) t.delete(end - 1, end)
        }
        b.backspace.setOnLongClickListener { b.number.setText(""); true }
        b.number.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = changed()
        })
        b.call.setOnClickListener { call() }
        changed()
        lifecycleScope.launch {
            val app = this@DialpadSheet.app
            val appCtx = ctx.applicationContext
            val (c, r) = withContext(Dispatchers.IO) {
                app.contacts.all() to (if (DefaultApp.canReadLog(appCtx)) CallLogRepo.recent(appCtx, 300).filter { !it.hidden }.map { it.number } else emptyList())
            }
            contacts = c
            recent = r.distinctBy { Phone.normalize(it) }
            changed()
        }
    }

    override fun onStart() {
        super.onStart()
        // Plein écran : les suggestions prennent la place au-dessus des touches.
        val d = dialog as? BottomSheetDialog ?: return
        d.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let {
            it.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
            it.requestLayout()
        }
        d.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        d.behavior.skipCollapsed = true
        if (app.prefs.dialTones && tones == null) tones = runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 70) }.getOrNull()
    }

    override fun onStop() {
        tones?.release()
        tones = null
        super.onStop()
    }

    private fun type(c: Char) {
        val t = b.number.text
        val start = b.number.selectionStart.takeIf { it >= 0 } ?: t.length
        val end = b.number.selectionEnd.takeIf { it >= 0 } ?: t.length
        t.replace(minOf(start, end), maxOf(start, end), c.toString())
        tone(c)
    }

    private fun tone(c: Char) {
        val g = tones ?: return
        val ringer = requireContext().getSystemService(AudioManager::class.java).ringerMode
        if (ringer != AudioManager.RINGER_MODE_NORMAL) return
        val tone = when (c) {
            in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (c - '0')
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> return
        }
        g.startTone(tone, 120)
    }

    /** Appui long : 0 → « + », 1 (clavier vide) → messagerie vocale. */
    private fun longKey(c: Char): Boolean = when {
        c == '0' -> { type('+'); b.keypad.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); true }
        c == '1' && b.number.text.isEmpty() -> {
            b.keypad.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            dismiss()
            if (!Dialer.voicemail(requireContext())) (activity as? MainActivity)?.snack("Impossible d'appeler la messagerie")
            true
        }
        else -> false
    }

    private fun call() {
        val n = b.number.text.toString().trim()
        if (n.isEmpty()) {
            // Clavier vide : rappelle le dernier numéro composé.
            val ctx = requireContext().applicationContext
            lifecycleScope.launch {
                val last = withContext(Dispatchers.IO) { if (DefaultApp.canReadLog(ctx)) CallLogRepo.lastOutgoing(ctx) else null }
                if (last != null && _b != null) { b.number.setText(last); b.number.setSelection(b.number.length()) }
            }
            return
        }
        dismiss()
        (activity as? MainActivity)?.call(n)
    }

    private fun changed() {
        _b ?: return
        val typed = b.number.text.toString()
        b.backspace.visibility = if (typed.isEmpty()) View.INVISIBLE else View.VISIBLE
        val digits = typed.filter { it.isDigit() }
        if (digits.isEmpty()) { adapter.submit(emptyList()); return }
        val out = ArrayList<Suggestion>()
        for (c in contacts) {
            val byName = !typed.contains('+') && T9.matchesName(c.name, digits)
            val num = c.numbers.firstOrNull { T9.matchesNumber(it.number, digits) }
            if (byName || num != null) out += Suggestion(c.name, (num ?: c.numbers.first()).number, c.lookupKey.ifEmpty { c.name }, c.photo)
            if (out.size >= 40) break
        }
        recent.filter { r -> T9.matchesNumber(r, digits) && out.none { Phone.same(it.number, r) } }
            .take(10).forEach { out += Suggestion(null, it, Phone.normalize(it), null) }
        adapter.submit(out)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<Suggestion> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Suggestion>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemContactBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val s = items[position]
            h.key = s.number
            h.v.name.text = s.name ?: Phone.display(s.number)
            h.v.subtitle.text = if (s.name != null) Phone.display(s.number) else "Récent"
            h.v.subtitle.visibility = View.VISIBLE
            h.v.avatar.set(s.name, s.key, null)
            s.photo?.let { uri ->
                lifecycleScope.launch {
                    val bm: Bitmap? = withContext(Dispatchers.IO) { app.contacts.photo(uri) }
                    if (h.key == s.number) h.v.avatar.set(s.name, s.key, bm)
                }
            }
            h.v.root.setOnClickListener {
                dismiss()
                (activity as? MainActivity)?.call(s.number)
            }
        }

        inner class H(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            var key: String? = null
        }
    }

    companion object {
        private const val ARG_NUMBER = "number"

        fun newInstance(number: String) = DialpadSheet().apply { arguments = Bundle().apply { putString(ARG_NUMBER, number) } }
    }
}
