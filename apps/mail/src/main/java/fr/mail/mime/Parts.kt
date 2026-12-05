package fr.mail.mime

import org.json.JSONArray
import org.json.JSONObject

/**
 * Une partie « feuille » d'un message (texte, HTML, pièce jointe, image intégrée), repérée par son
 * numéro de section IMAP (« 1.2 ») : on ne télécharge que ce qu'il faut.
 */
data class Part(
    val id: String,
    val type: String,
    val charset: String? = null,
    val encoding: String? = null,
    val size: Long = 0,
    val name: String? = null,
    val cid: String? = null,
    val attachment: Boolean = false,
) {
    val isText get() = type == "text/plain"
    val isHtml get() = type == "text/html"
    val isImage get() = type.startsWith("image/")

    fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("charset", charset).put("enc", encoding)
        .put("size", size).put("name", name).put("cid", cid).put("att", attachment)

    companion object {
        fun from(o: JSONObject) = Part(
            o.getString("id"), o.getString("type"), o.optString("charset").ifEmpty { null }, o.optString("enc").ifEmpty { null },
            o.optLong("size"), o.optString("name").ifEmpty { null }, o.optString("cid").ifEmpty { null }, o.optBoolean("att"),
        )

        fun list(json: String?): List<Part> = runCatching {
            val a = JSONArray(json ?: return emptyList())
            (0 until a.length()).map { from(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        fun json(parts: List<Part>): String = JSONArray().apply { parts.forEach { put(it.json()) } }.toString()
    }
}

/** Arbre MIME (BODYSTRUCTURE ou message analysé). */
sealed class Node {
    data class Multi(val subtype: String, val children: List<Node>) : Node()
    data class Leaf(val part: Part) : Node()
}

/** Ce qu'on affiche d'un message : partie texte, partie HTML, pièces jointes, images intégrées. */
data class Layout(val text: Part?, val html: Part?, val attachments: List<Part>, val inline: List<Part>) {
    companion object {
        /**
         * multipart/alternative : la dernière version texte et la dernière HTML ; multipart/related : la
         * première partie est le corps, les autres des images intégrées ; le reste est joint.
         */
        fun of(root: Node): Layout {
            var text: Part? = null
            var html: Part? = null
            val attachments = ArrayList<Part>()
            val inline = ArrayList<Part>()
            fun visit(n: Node, body: Boolean, related: Boolean) {
                when (n) {
                    is Node.Leaf -> {
                        val p = n.part
                        when {
                            body && !p.attachment && p.isText && text == null -> text = p
                            body && !p.attachment && p.isHtml && html == null -> html = p
                            related && p.cid != null && !p.attachment -> inline += p
                            p.cid != null && p.isImage && !p.attachment && p.name == null -> inline += p
                            else -> attachments += p
                        }
                    }
                    is Node.Multi -> when (n.subtype) {
                        "alternative" -> {
                            // On parcourt de la fin : la version la plus riche d'abord.
                            for (c in n.children.reversed()) visit(c, body, related)
                        }
                        "related" -> n.children.forEachIndexed { i, c -> visit(c, body && i == 0, true) }
                        else -> n.children.forEachIndexed { i, c ->
                            // multipart/mixed : le corps est la première partie ; les textes suivants (signatures de
                            // liste) restent dans le corps s'il n'y en a pas encore.
                            visit(c, body && (i == 0 || c is Node.Leaf && !c.part.attachment && (c.part.isText || c.part.isHtml)), related)
                        }
                    }
                }
            }
            visit(root, body = true, related = false)
            // Message sans texte (que du HTML) ou HTML joint : rien de spécial.
            return Layout(text, html, attachments.filter { it != text && it != html }, inline)
        }
    }
}
