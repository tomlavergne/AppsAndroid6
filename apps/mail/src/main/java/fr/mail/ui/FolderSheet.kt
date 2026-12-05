package fr.mail.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import fr.mail.R
import fr.mail.data.Account
import fr.mail.data.Folder
import fr.mail.data.Role

/** Ce que montre la liste : toutes les boîtes de réception, un dossier, les suivis, la boîte d'envoi. */
sealed class Place {
    data object Inboxes : Place()
    data object Flagged : Place()
    data object Outbox : Place()
    data class In(val folderId: Long) : Place()

    val code: Long get() = when (this) { Inboxes -> -1; Flagged -> -2; Outbox -> -3; is In -> folderId }

    companion object {
        fun of(code: Long): Place = when (code) { -1L -> Inboxes; -2L -> Flagged; -3L -> Outbox; else -> In(code) }
    }
}

/** Choix du dossier : feuille du bas, comptes et dossiers avec le nombre de non lus. */
object FolderSheet {
    fun icon(role: Role) = when (role) {
        Role.INBOX -> R.drawable.ic_inbox
        Role.SENT -> R.drawable.ic_send
        Role.DRAFTS -> R.drawable.ic_edit
        Role.ARCHIVE, Role.ALL -> R.drawable.ic_archive
        Role.JUNK -> R.drawable.ic_junk
        Role.TRASH -> R.drawable.ic_delete
        Role.OTHER -> R.drawable.ic_folder
    }

    fun show(
        a: AppCompatActivity, accounts: List<Account>, folders: Map<Long, List<Folder>>, outbox: Int, current: Place,
        onPick: (Place) -> Unit, onAddAccount: () -> Unit,
    ) {
        val dp = a.resources.displayMetrics.density
        val sheet = BottomSheetDialog(a)
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, (8 * dp).toInt(), 0, (24 * dp).toInt()) }
        val primary = MaterialColors.getColor(box, androidx.appcompat.R.attr.colorPrimary)

        fun header(text: String) = box.addView(TextView(a).apply {
            this.text = text
            setTextAppearance(R.style.L_Small)
            setPadding((20 * dp).toInt(), (16 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
        })

        fun row(iconRes: Int, label: String, count: Int, indent: Int, selected: Boolean, click: () -> Unit) {
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (48 * dp).toInt()
                setPadding(((20 + indent * 16) * dp).toInt(), 0, (20 * dp).toInt(), 0)
                val tv = android.util.TypedValue()
                a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                if (selected) setBackgroundColor(a.getColor(fr.suite.core.ui.R.color.surface_high))
                setOnClickListener { sheet.dismiss(); click() }
            }
            row.addView(ImageView(a).apply {
                setImageResource(iconRes)
                imageTintList = android.content.res.ColorStateList.valueOf(if (selected) primary else a.getColor(fr.suite.core.ui.R.color.on_surface_variant))
            }, LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
            row.addView(TextView(a).apply {
                text = label
                setTextAppearance(R.style.L_Primary)
                if (selected) setTextColor(primary)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding((20 * dp).toInt(), 0, (8 * dp).toInt(), 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (count > 0) row.addView(TextView(a).apply { text = "$count"; setTextAppearance(R.style.L_Secondary) })
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val inboxUnread = folders.values.flatten().filter { it.role == Role.INBOX }.sumOf { it.unread }
        if (accounts.size > 1) row(R.drawable.ic_inbox, "Toutes les boîtes de réception", inboxUnread, 0, current == Place.Inboxes) { onPick(Place.Inboxes) }
        row(R.drawable.ic_star_border, "Suivis", 0, 0, current == Place.Flagged) { onPick(Place.Flagged) }
        if (outbox > 0) row(R.drawable.ic_send, "Boîte d'envoi", outbox, 0, current == Place.Outbox) { onPick(Place.Outbox) }
        for (acc in accounts) {
            header(acc.email)
            for (f in folders[acc.id].orEmpty()) {
                val count = if (f.role == Role.SENT || f.role == Role.TRASH || f.role == Role.DRAFTS || f.role == Role.ALL) 0 else f.unread
                val indent = if (f.role == Role.OTHER) f.depth.coerceAtMost(4) else 0
                row(icon(f.role), f.label, count, indent, current == Place.In(f.id)) { onPick(Place.In(f.id)) }
            }
        }
        box.addView(View(a), LinearLayout.LayoutParams(1, (8 * dp).toInt()))
        row(R.drawable.ic_add, "Ajouter un compte", 0, 0, false, onAddAccount)
        sheet.setContentView(ScrollView(a).apply { addView(box) })
        sheet.show()
    }
}
