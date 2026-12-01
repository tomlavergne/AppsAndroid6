package fr.musique.tags

/**
 * Correspondance entre un chemin de fichier et un identifiant de document SAF
 * (fournisseur com.android.externalstorage.documents) : « VOLUME:chemin/relatif ».
 */
object PathMap {
    /** « /storage/1A2B-3C4D/Music/a.mp3 » → (« 1A2B-3C4D », « Music/a.mp3 »). */
    fun split(path: String): Pair<String, String>? {
        val p = path.replace(Regex("/+"), "/")
        for (prefix in listOf("/storage/emulated/0/", "/sdcard/", "/storage/self/primary/")) {
            if (p.startsWith(prefix)) return "primary" to p.removePrefix(prefix)
        }
        val m = Regex("^/(?:storage|mnt/media_rw)/([^/]+)/(.+)$").find(p) ?: return null
        val vol = m.groupValues[1]
        if (vol == "emulated" || vol == "self") return null
        return vol to m.groupValues[2]
    }

    fun documentId(path: String): String? = split(path)?.let { (vol, rel) -> "$vol:$rel" }

    /** L'arborescence autorisée [treeDocId] (« VOL: » ou « VOL:Dossier ») contient-elle [docId] ? */
    fun covers(treeDocId: String, docId: String): Boolean {
        if (treeDocId.endsWith(":")) return docId.startsWith(treeDocId)
        return docId == treeDocId || docId.startsWith("$treeDocId/")
    }

    /** Libellé lisible d'une arborescence : « Carte SD › Music ». */
    fun label(treeDocId: String): String {
        val vol = treeDocId.substringBefore(':')
        val rel = treeDocId.substringAfter(':', "")
        val root = if (vol == "primary") "Mémoire interne" else "Carte SD ($vol)"
        return if (rel.isEmpty()) root else "$root › ${rel.replace("/", " › ")}"
    }
}
