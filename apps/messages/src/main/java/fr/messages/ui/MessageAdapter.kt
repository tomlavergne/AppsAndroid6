package fr.messages.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import fr.messages.R
import fr.messages.data.Message
import fr.messages.data.Part
import fr.messages.data.Status
import fr.messages.data.Threads
import fr.messages.databinding.ItemDateBinding
import fr.messages.databinding.ItemMessageBinding
import fr.suite.core.ui.R as CoreR

/** Élément du fil : séparateur de jour ou message. */
sealed class Item {
    class Day(val label: String) : Item()
    class Msg(val m: Message, val sender: String?, val showMeta: Boolean, val sim: String?) : Item()
}

class MessageAdapter(
    private val load: (ImageView, Uri) -> Unit,
    private val onClick: (Message) -> Unit,
    private val onLongClick: (Message) -> Unit,
    private val onPart: (Part) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    class DayVH(val b: ItemDateBinding) : RecyclerView.ViewHolder(b.root)
    class MsgVH(val b: ItemMessageBinding) : RecyclerView.ViewHolder(b.root)

    var items: List<Item> = emptyList()
        set(v) {
            field = v
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

    /** Message trouvé par la recherche, surligné. */
    var highlight = -1L
    var highlightMms = false

    override fun getItemCount() = items.size
    override fun getItemViewType(position: Int) = if (items[position] is Item.Day) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == 0) DayVH(ItemDateBinding.inflate(inf, parent, false)) else MsgVH(ItemMessageBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        when (val it = items[position]) {
            is Item.Day -> (h as DayVH).b.label.text = it.label
            is Item.Msg -> bind(h as MsgVH, it)
        }
    }

    private fun bind(h: MsgVH, item: Item.Msg) {
        val m = item.m
        val b = h.b
        val ctx = b.root.context
        val d = ctx.resources.displayMetrics.density
        val maxW = (ctx.resources.displayMetrics.widthPixels * 0.78f).toInt()
        b.row.gravity = if (m.incoming) Gravity.START else Gravity.END

        val bg: Int
        val fg: Int
        if (m.incoming) {
            bg = ContextCompat.getColor(ctx, CoreR.color.surface_high)
            fg = ContextCompat.getColor(ctx, CoreR.color.on_bg)
        } else {
            bg = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorPrimaryContainer, Color.GRAY)
            fg = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnPrimaryContainer, Color.BLACK)
        }
        val highlighted = m.id == highlight && m.mms == highlightMms
        b.bubble.backgroundTintList = ColorStateList.valueOf(
            if (highlighted) MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorTertiaryContainer, bg) else bg
        )

        b.sender.visibility = if (item.sender != null) View.VISIBLE else View.GONE
        b.sender.text = item.sender

        b.subject.visibility = if (m.subject.isNullOrBlank()) View.GONE else View.VISIBLE
        b.subject.text = m.subject
        b.subject.setTextColor(fg)
        b.subject.maxWidth = maxW

        b.media.removeAllViews()
        val media = m.parts.filter { !it.isText && !it.isSmil }
        b.media.visibility = if (media.isEmpty()) View.GONE else View.VISIBLE
        for (p in media) {
            if (p.type.startsWith("image/")) {
                val iv = ImageView(ctx).apply {
                    adjustViewBounds = true
                    maxWidth = minOf(maxW, (260 * d).toInt())
                    maxHeight = (320 * d).toInt()
                    minimumWidth = (120 * d).toInt()
                    minimumHeight = (90 * d).toInt()
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "Photo"
                    setOnClickListener { onPart(p) }
                    setOnLongClickListener { onLongClick(m); true }
                }
                b.media.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (4 * d).toInt(); bottomMargin = (4 * d).toInt()
                })
                load(iv, Threads.partUri(p.id))
            } else {
                val (icon, label) = when {
                    p.type.startsWith("video/") -> R.drawable.ic_video to "Vidéo"
                    p.type.startsWith("audio/") -> R.drawable.ic_audio to "Audio"
                    p.type.contains("vcard", true) -> R.drawable.ic_file to "Contact"
                    else -> R.drawable.ic_file to (p.name ?: "Pièce jointe")
                }
                val tv = TextView(ctx).apply {
                    text = label
                    setTextColor(fg)
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = (44 * d).toInt()
                    compoundDrawablePadding = (8 * d).toInt()
                    setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                    TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(fg))
                    setOnClickListener { onPart(p) }
                    setOnLongClickListener { onLongClick(m); true }
                }
                b.media.addView(tv)
            }
        }

        val body = when {
            m.notDownloaded -> "MMS" + (if (m.size > 0) " de " + Fmt.size(m.size) else "") + " pas encore téléchargé · toucher pour le télécharger"
            else -> m.body
        }
        b.body.visibility = if (body.isBlank()) View.GONE else View.VISIBLE
        b.body.text = body
        b.body.setTextColor(fg)
        b.body.setLinkTextColor(fg)
        b.body.maxWidth = maxW
        if (m.body.isNotBlank()) b.body.movementMethod = LinkMovementMethod.getInstance()

        val status = when (m.status) {
            Status.SENDING -> "Envoi…"
            Status.FAILED -> "Échec · toucher pour réessayer"
            Status.DELIVERED -> "Distribué"
            Status.NOT_DELIVERED -> "Non distribué"
            else -> null
        }
        val showMeta = item.showMeta || m.status == Status.SENDING || m.status == Status.FAILED || highlighted
        b.meta.visibility = if (showMeta) View.VISIBLE else View.GONE
        b.meta.text = listOfNotNull(Fmt.time(m.date), status, item.sim).joinToString(" · ")
        b.meta.setTextColor(
            if (m.status == Status.FAILED) MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorError, Color.RED)
            else ContextCompat.getColor(ctx, CoreR.color.muted)
        )

        b.bubble.setOnClickListener { onClick(m) }
        b.bubble.setOnLongClickListener { onLongClick(m); true }
        b.body.setOnClickListener { onClick(m) }
        b.body.setOnLongClickListener { onLongClick(m); true }
    }
}
