package fr.auth.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import fr.auth.data.Account
import fr.auth.data.Otp
import fr.auth.databinding.ItemAccountBinding
import fr.suite.core.ui.R as UiR

/** Liste des comptes ; [tick] rafraîchit les codes et les compteurs sans tout redessiner. */
class AccountAdapter(
    private val onTap: (Account) -> Unit,
    private val onLong: (Account, View) -> Unit,
) : RecyclerView.Adapter<AccountAdapter.Holder>() {
    var items: List<Account> = emptyList()
        private set

    fun submit(list: List<Account>) {
        items = list
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    fun tick() {
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size, TICK)
    }

    class Holder(val b: ItemAccountBinding) : RecyclerView.ViewHolder(b.root)

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemAccountBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) code(h, items[position]) else onBindViewHolder(h, position)
    }

    override fun onBindViewHolder(h: Holder, position: Int) {
        val a = items[position]
        val ctx = h.b.root.context
        h.b.title.text = a.title
        val sub = if (a.issuer.isNotBlank()) a.name else ""
        h.b.name.text = sub
        h.b.name.visibility = if (sub.isBlank()) View.GONE else View.VISIBLE
        h.b.letter.text = a.title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
        val (bg, fg) = LETTER_COLORS[(a.title.lowercase().hashCode() and 0x7FFFFFFF) % LETTER_COLORS.size]
        h.b.letter.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bg))
        h.b.letter.setTextColor(ContextCompat.getColor(ctx, fg))
        h.b.root.setOnClickListener { onTap(a) }
        h.b.root.setOnLongClickListener { onLong(a, it); true }
        code(h, a)
    }

    private fun code(h: Holder, a: Account) {
        val now = System.currentTimeMillis()
        val code = Otp.code(a, now)
        h.b.code.text = Otp.spaced(code)
        h.b.code.contentDescription = code.toList().joinToString(" ")
        val left = Otp.remaining(a, now)
        h.b.seconds.text = left.toString()
        val p = a.period * 1000L
        h.b.timer.progress = ((p - now.mod(p)) * 1000 / p).toInt()
        // Les dernières secondes : le code va changer, mieux vaut attendre le suivant.
        h.b.code.alpha = if (left <= 5) 0.5f else 1f
    }

    companion object {
        private const val TICK = "tick"
        private val LETTER_COLORS = listOf(
            UiR.color.accent_coral_pc to UiR.color.accent_coral_opc,
            UiR.color.accent_blue_pc to UiR.color.accent_blue_opc,
            UiR.color.accent_green_pc to UiR.color.accent_green_opc,
            UiR.color.accent_purple_pc to UiR.color.accent_purple_opc,
            UiR.color.accent_yellow_pc to UiR.color.accent_yellow_opc,
            UiR.color.accent_pink_pc to UiR.color.accent_pink_opc,
            UiR.color.accent_cyan_pc to UiR.color.accent_cyan_opc,
        )
    }
}
