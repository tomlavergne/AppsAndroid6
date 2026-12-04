package fr.epure.launcher.data

/** Un emplacement où se trouve une app : une case de l'accueil, ou un dossier. */
sealed interface Slot {
    data class Home(val cell: Int) : Slot
    data class Folder(val id: String) : Slot
}

/** Un dossier de l'accueil : un nom et des apps, dans l'ordre. */
class Folder(var name: String, val apps: MutableList<String>)

/**
 * Ce que l'utilisateur a choisi : position des apps et des dossiers sur l'accueil (case par case),
 * contenu des dossiers, renommages, apps masquées. Il n'y a pas de tiroir : toute app non masquée
 * est sur l'accueil ou dans un dossier (voir [arrange]). L'accueil a autant de pages que nécessaire ;
 * la case n° k est sur la page k / (cases par page). Une app est désignée par sa clé, le nom
 * de composant aplati « paquet/classe » ; une case qui contient un dossier vaut « folder:<id> ».
 * Une app n'occupe qu'un seul emplacement à la fois (case ou dossier).
 * Pur Kotlin, sans Android, pour être testé directement.
 */
class LauncherState {
    /** Case de l'accueil (page × cases par page + rangée × colonnes + colonne) → clé d'app ou référence de dossier. */
    val home: MutableMap<Int, String> = mutableMapOf()
    /**
     * Apps à poser sur l'accueil dès que la grille est mesurée : apps par défaut du premier
     * lancement, ou apps de l'ancien dock (supprimé). Voir [flushPending].
     */
    val pending: MutableList<String> = mutableListOf()
    val folders: MutableMap<String, Folder> = mutableMapOf()
    val renames: MutableMap<String, String> = mutableMapOf()
    val hidden: MutableSet<String> = mutableSetOf()
    var columns: Int = 4
        private set
    /** Couleur de fond unie (ARGB opaque), ou null pour afficher le fond d'écran Android. */
    var backgroundColor: Int? = null
    /** Mode gants : icônes plus grandes de 12 dp, cases plus hautes. */
    var largeIcons: Boolean = false
    /** Noms sous les icônes de l'accueil (le tiroir et les dossiers les gardent toujours). */
    var showLabels: Boolean = true
    /** Taille des icônes (dp) : plus il y a de place par case, plus elles sont grandes ; +12 en mode gants. */
    val iconDp: Int
        get() = when (columns) { 2 -> 72; 3 -> 60; else -> 48 } + if (largeIcons) 12 else 0

    /** Faux tant que les apps par défaut n'ont pas été proposées au premier lancement. */
    var initialized: Boolean = false

    // --- Emplacements ---

    fun isOnHome(key: String) = key in home.values

    /** App ou référence de dossier dans une case. */
    operator fun get(slot: Slot): String? = when (slot) {
        is Slot.Home -> home[slot.cell]
        is Slot.Folder -> null
    }

    private operator fun set(slot: Slot, value: String?) {
        when (slot) {
            is Slot.Home -> if (value == null) home.remove(slot.cell) else home[slot.cell] = value
            is Slot.Folder -> error("un dossier n'est pas une case")
        }
    }

    /** Où se trouve l'app, ou null si elle n'est pas encore posée (ou masquée). */
    fun locate(key: String): Slot? =
        home.entries.firstOrNull { it.value == key }?.let { Slot.Home(it.key) }
            ?: folders.entries.firstOrNull { key in it.value.apps }?.let { Slot.Folder(it.key) }

    /** Case du dossier sur l'accueil. */
    fun cellOfFolder(id: String): Int? = home.entries.firstOrNull { it.value == folderRef(id) }?.key

    fun firstFreeCell(capacity: Int, except: Int = -1): Int? =
        (0 until capacity).firstOrNull { it != except && it !in home }

    /**
     * Pose l'app sur [target].
     * - Case d'accueil contenant un dossier, ou [Slot.Folder] : l'app rejoint le dossier.
     * - App déjà sur une case : l'occupant de la cible prend sa place (échange).
     * - App venant du tiroir ou d'un dossier : l'occupant de la case glisse vers la première case libre.
     * Renvoie faux, sans rien changer, si la cible est hors de la grille ou si l'accueil est plein.
     */
    fun place(key: String, target: Slot, capacity: Int): Boolean {
        val cell = when (target) {
            is Slot.Home -> target.cell.takeIf { it in 0 until capacity } ?: return false
            is Slot.Folder -> return addToFolder(key, target.id)
        }
        folderIdOf(this[target])?.let { return addToFolder(key, it) }

        val from = locate(key)
        if (from == target) return true
        val occupant = this[target]
        when (from) {
            is Slot.Home -> this[from] = occupant
            else -> if (occupant != null) {
                val free = firstFreeCell(capacity, except = cell) ?: return false
                home[free] = occupant
            }
        }
        if (from is Slot.Folder) folders[from.id]?.apps?.remove(key)
        this[target] = key
        if (from is Slot.Folder) cleanupFolder(from.id)
        return true
    }

    private fun addToFolder(key: String, id: String): Boolean {
        val folder = folders[id] ?: return false
        val from = locate(key)
        if (from == Slot.Folder(id)) return true
        detach(key, from)
        folder.apps.add(key)
        if (from is Slot.Folder) cleanupFolder(from.id)
        return true
    }

    /**
     * App lâchée au centre de la case [cell] : si la case contient une autre app, les deux forment un
     * nouveau dossier ; si elle contient un dossier, l'app le rejoint ; si elle est vide, l'app s'y pose.
     */
    fun combine(key: String, cell: Int, capacity: Int, name: String = DEFAULT_FOLDER_NAME): Boolean {
        val occupant = home[cell] ?: return place(key, Slot.Home(cell), capacity)
        if (occupant == key) return true
        folderIdOf(occupant)?.let { return addToFolder(key, it) }
        val from = locate(key)
        detach(key, from)
        val id = newFolderId()
        folders[id] = Folder(name, mutableListOf(occupant, key))
        home[cell] = folderRef(id)
        if (from is Slot.Folder) cleanupFolder(from.id)
        return true
    }

    /** Déplace un dossier sur une case de l'accueil ; l'occupant de la case prend sa place. */
    fun moveFolder(id: String, cell: Int, capacity: Int): Boolean {
        if (cell !in 0 until capacity) return false
        val from = cellOfFolder(id) ?: return false
        if (from == cell) return true
        val occupant = home[cell]
        if (occupant == null) home.remove(from) else home[from] = occupant
        home[cell] = folderRef(id)
        return true
    }

    fun renameFolder(id: String, name: String?) {
        val clean = name?.replace(Regex("[\\t\\n\\r]"), " ")?.trim()
        folders[id]?.name = if (clean.isNullOrEmpty()) DEFAULT_FOLDER_NAME else clean
    }

    /** Supprime le dossier et sa case ; ses apps seront reposées par [arrange]. */
    fun removeFolder(id: String) {
        cellOfFolder(id)?.let { home.remove(it) }
        folders.remove(id)
    }

    /** Défait le dossier : ses apps reprennent sa case puis les premières cases libres. */
    fun dissolveFolder(id: String, capacity: Int) {
        val folder = folders[id] ?: return
        val cell = cellOfFolder(id)
        removeFolder(id)
        val apps = folder.apps.toList()
        var rest = apps
        if (cell != null && apps.isNotEmpty()) {
            home[cell] = apps[0]
            rest = apps.drop(1)
        }
        for (key in rest) home[firstFreeCell(capacity) ?: break] = key
    }

    /** Un dossier réduit à une app redevient cette app ; vide, il disparaît. */
    private fun cleanupFolder(id: String) {
        val folder = folders[id] ?: return
        if (folder.apps.size >= 2) return
        val cell = cellOfFolder(id)
        folders.remove(id)
        if (cell == null) return
        val last = folder.apps.firstOrNull()
        if (last == null) home.remove(cell) else home[cell] = last
    }

    private fun detach(key: String, from: Slot?) {
        when (from) {
            is Slot.Home -> home.remove(from.cell)
            is Slot.Folder -> folders[from.id]?.apps?.remove(key)
            null -> Unit
        }
    }

    private fun newFolderId(): String {
        var n = folders.keys.mapNotNull { it.toIntOrNull() }.maxOrNull()?.plus(1) ?: 1
        while (n.toString() in folders) n++
        return n.toString()
    }

    /** Ajoute l'app à la première case libre de l'accueil (elle quitte son dossier). */
    fun addToHome(key: String, capacity: Int): Boolean {
        if (isOnHome(key)) return true
        val free = firstFreeCell(capacity) ?: return false
        return place(key, Slot.Home(free), capacity)
    }

    /**
     * Pose les apps de [pending] dans les premières cases libres (celles déjà placées ou sans place
     * restent dans le tiroir). Renvoie vrai si la liste n'était pas vide.
     */
    fun flushPending(capacity: Int): Boolean {
        if (pending.isEmpty()) return false
        for (key in pending) if (locate(key) == null) addToHome(key, capacity)
        pending.clear()
        return true
    }

    /** Retire l'app de l'accueil ou de son dossier (elle sera reposée par [arrange] si elle n'est pas masquée). */
    fun remove(key: String) {
        val from = locate(key)
        detach(key, from)
        if (from is Slot.Folder) cleanupFolder(from.id)
    }

    /** Change le nombre de colonnes en gardant chaque élément sur sa rangée et sa colonne quand c'est possible. */
    fun changeColumns(value: Int) {
        val newColumns = value.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        val old = columns
        if (newColumns == old) return
        val entries = home.toSortedMap()
        home.clear()
        val overflow = mutableListOf<String>()
        for ((cell, value) in entries) {
            val row = cell / old
            val col = cell % old
            if (col < newColumns) home[row * newColumns + col] = value else overflow += value
        }
        columns = newColumns
        var next = 0
        for (value in overflow) {
            while (next in home) next++
            home[next] = value
        }
    }

    fun restoreColumns(value: Int) {
        columns = value.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    }

    /**
     * Ramène dans la grille ce qui est posé au-delà de sa dernière case (écran plus petit, moins de
     * colonnes). Renvoie vrai si quelque chose a bougé. Ce qui ne rentre pas reste mémorisé, invisible.
     */
    fun fitToCapacity(capacity: Int): Boolean {
        var changed = false
        for ((cell, value) in home.filterKeys { it >= capacity }.toSortedMap()) {
            val free = firstFreeCell(capacity) ?: break
            home.remove(cell)
            home[free] = value
            changed = true
        }
        return changed
    }

    // --- Noms et apps masquées ---

    /** Un nom vide (ou égal au nom d'origine) efface le renommage. */
    fun rename(key: String, label: String?, original: String? = null) {
        val clean = label?.replace(Regex("[\\t\\n\\r]"), " ")?.trim()
        if (clean.isNullOrEmpty() || clean == original) renames.remove(key) else renames[key] = clean
    }

    fun labelFor(key: String, original: String): String = renames[key] ?: original

    /** Masque l'app : elle quitte l'accueil (ou son dossier). */
    fun hide(key: String) {
        hidden.add(key)
        remove(key)
    }

    // --- Accueil sans tiroir, en pages ---

    /**
     * Toutes les apps de [visible] (sauf masquées) sont sur l'accueil : celles qui n'y sont pas vont
     * dans les premières cases libres, dans l'ordre de la liste ; les masquées en sont retirées.
     * Renvoie vrai si quelque chose a changé.
     */
    fun arrange(visible: List<String>, capacity: Int): Boolean {
        var changed = false
        for (key in hidden.toList()) if (locate(key) != null) { remove(key); changed = true }
        for (key in visible) {
            if (key in hidden || locate(key) != null) continue
            home[firstFreeCell(capacity) ?: break] = key
            changed = true
        }
        return changed
    }

    /** Nombre de pages pour [perPage] cases par page, en gardant de quoi poser [incoming] éléments de plus. */
    fun pageCount(perPage: Int, incoming: Int = 0): Int {
        if (perPage <= 0) return 1
        val last = home.keys.maxOrNull() ?: -1
        val byLast = last / perPage + 1
        val byCount = (home.size + incoming + perPage - 1) / perPage
        return maxOf(1, byLast, byCount)
    }

    /** Supprime les pages vides (sauf la dernière utilisée) : les pages suivantes remontent. Vrai si changé. */
    fun compactPages(perPage: Int): Boolean {
        if (perPage <= 0 || home.isEmpty()) return false
        val used = home.keys.map { it / perPage }.toSortedSet()
        val shift = used.withIndex().associate { (i, page) -> page to page - i }
        if (shift.values.all { it == 0 }) return false
        val moved = home.entries.associate { (cell, v) -> (cell - shift.getValue(cell / perPage) * perPage) to v }
        home.clear()
        home.putAll(moved)
        return true
    }

    fun unhide(key: String) {
        hidden.remove(key)
    }

    /**
     * Remplace partout (accueil, dossiers) les apps du paquet [pkg] par [key] : les Paramètres
     * d'Android deviennent Réglages. Renvoie true si l'état a changé.
     */
    fun replacePackage(pkg: String, key: String): Boolean {
        fun owned(k: String?) = k != null && k.substringBefore('/') == pkg
        var changed = false
        var placed = locate(key) != null
        for ((cell, value) in home.toList()) {
            if (!owned(value)) continue
            if (placed) home.remove(cell) else { home[cell] = key; placed = true }
            changed = true
        }
        for (id in folders.keys.toList()) {
            val apps = folders[id]!!.apps
            for (i in apps.indices.reversed()) {
                if (!owned(apps[i])) continue
                if (placed) apps.removeAt(i) else { apps[i] = key; placed = true }
                changed = true
            }
            cleanupFolder(id)
        }
        if (pending.removeAll { owned(it) }) {
            if (!placed && key !in pending) pending.add(key)
            changed = true
        }
        return changed
    }

    /** Oublie une app (clé) qui n'existe plus : sa case ou sa place de dossier se libère. */
    fun forgetKey(key: String) {
        remove(key)
        pending.remove(key)
    }

    /** Oublie tout ce qui concerne un paquet désinstallé. */
    fun forgetPackage(pkg: String) {
        fun owned(key: String?) = key != null && key.substringBefore('/') == pkg
        home.entries.removeAll { owned(it.value) }
        pending.removeAll { owned(it) }
        for (id in folders.keys.toList()) {
            if (folders[id]!!.apps.removeAll { owned(it) }) cleanupFolder(id)
        }
        renames.keys.removeAll { owned(it) }
        hidden.removeAll { owned(it) }
    }

    // --- Sérialisation en chaînes simples (une ligne par entrée) ---

    fun encodeHome(): String = home.toSortedMap().entries.joinToString("\n") { "${it.key}\t${it.value}" }
    fun encodePending(): String = pending.joinToString("\n")
    fun encodeFolders(): String =
        folders.entries.joinToString("\n") { (id, f) -> "$id\t${f.name}\t${f.apps.joinToString(",")}" }
    fun encodeRenames(): String = renames.entries.joinToString("\n") { "${it.key}\t${it.value}" }
    fun encodeHidden(): String = hidden.sorted().joinToString("\n")

    /**
     * [legacyFavorites] : ancienne liste ordonnée des favoris (avant la grille à cases),
     * utilisée seulement si [home] est absent ; elle est posée case par case depuis le début.
     * [pending] : apps à poser sur l'accueil (dont l'ancien dock : une clé par ligne, lignes vides ignorées).
     */
    fun decode(
        home: String?,
        pending: String?,
        renames: String?,
        hidden: String?,
        legacyFavorites: String? = null,
        folders: String? = null,
    ) {
        this.home.clear()
        if (home != null) {
            for ((cell, value) in pairs(home)) cell.toIntOrNull()?.takeIf { it >= 0 }?.let { this.home[it] = value }
        } else {
            lines(legacyFavorites).distinct().forEachIndexed { i, key -> this.home[i] = key }
        }
        this.pending.clear()
        this.pending.addAll(lines(pending).filter { folderIdOf(it) == null }.distinct())

        this.folders.clear()
        for (line in lines(folders)) {
            val parts = line.split('\t')
            if (parts.size != 3 || parts[0].isEmpty()) continue
            this.folders[parts[0]] = Folder(parts[1].ifEmpty { DEFAULT_FOLDER_NAME }, parts[2].split(',').filter { it.isNotEmpty() }.toMutableList())
        }

        // Cohérence : une app à un seul endroit (accueil, puis dossier) ; pas de dossier orphelin.
        val placed = this.home.values.toSet()
        this.home.entries.removeAll { e -> folderIdOf(e.value)?.let { it !in this.folders } ?: false }
        val referenced = this.home.values.mapNotNull { folderIdOf(it) }.toSet()
        this.folders.keys.retainAll(referenced)
        val seen = mutableSetOf<String>()
        for (f in this.folders.values) f.apps.removeAll { it in placed || !seen.add(it) }
        for (id in this.folders.keys.toList()) cleanupFolder(id)

        this.renames.clear()
        this.renames.putAll(pairs(renames))
        this.hidden.clear()
        this.hidden.addAll(lines(hidden))
    }

    private fun lines(s: String?) = s?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    private fun pairs(s: String?): List<Pair<String, String>> = lines(s).mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab > 0 && tab < line.length - 1) line.substring(0, tab) to line.substring(tab + 1) else null
    }

    companion object {
        const val DEFAULT_FOLDER_NAME = "Dossier"
        const val MIN_COLUMNS = 2
        const val MAX_COLUMNS = 5
        private const val FOLDER_PREFIX = "folder:"

        fun folderRef(id: String) = FOLDER_PREFIX + id

        /** Identifiant du dossier si la valeur d'une case en désigne un, sinon null. */
        fun folderIdOf(value: String?): String? =
            value?.takeIf { it.startsWith(FOLDER_PREFIX) }?.removePrefix(FOLDER_PREFIX)
    }
}
