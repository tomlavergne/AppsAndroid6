package fr.mail.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import fr.mail.R
import fr.mail.mime.Address

/** Adresse telle qu'on l'écrit dans un champ : « "Dupont, Marie" <m@x.fr> », lisible et relue par Mime.addresses. */
fun field(a: Address): String = when {
    a.name.isBlank() -> a.email
    a.name.any { it in ",;<>\"@()" } -> "\"" + a.name.replace("\"", "") + "\" <" + a.email + ">"
    else -> a.name + " <" + a.email + ">"
}

/**
 * Suggestions de destinataires : adresses des contacts du téléphone (si l'accès est accordé) et
 * correspondants déjà connus de l'app.
 */
class Recipients(private val ctx: Context, private val known: () -> List<Address>) : BaseAdapter(), Filterable {
    private var items: List<Address> = emptyList()

    private fun allowed() = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(android.R.layout.simple_list_item_2, parent, false)
        val a = items[position]
        v.findViewById<TextView>(android.R.id.text1).apply { text = a.display; setTextAppearance(R.style.L_Primary) }
        v.findViewById<TextView>(android.R.id.text2).apply { text = if (a.name.isBlank()) "" else a.email; setTextAppearance(R.style.L_Secondary) }
        return v
    }

    override fun getFilter() = object : Filter() {
        override fun performFiltering(q: CharSequence?): FilterResults {
            val s = q?.toString()?.trim().orEmpty()
            val out = LinkedHashMap<String, Address>()
            if (s.isNotEmpty()) {
                if (allowed()) runCatching {
                    ctx.contentResolver.query(
                        Uri.withAppendedPath(Email.CONTENT_FILTER_URI, Uri.encode(s)),
                        arrayOf(Email.DISPLAY_NAME_PRIMARY, Email.ADDRESS), null, null, null,
                    )?.use { c ->
                        while (c.moveToNext() && out.size < 20) {
                            val email = c.getString(1)?.trim() ?: continue
                            out.getOrPut(email.lowercase()) { Address(c.getString(0).orEmpty(), email) }
                        }
                    }
                }
                val low = s.lowercase()
                for (a in known()) {
                    if (out.size >= 30) break
                    if (a.email.lowercase().contains(low) || a.name.lowercase().contains(low)) out.getOrPut(a.email.lowercase()) { a }
                }
            }
            return FilterResults().apply { values = out.values.toList(); count = out.size }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(q: CharSequence?, r: FilterResults?) {
            items = (r?.values as? List<Address>) ?: emptyList()
            if (items.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }

        override fun convertResultToString(v: Any?) = (v as? Address)?.let { field(it) } ?: ""
    }
}
