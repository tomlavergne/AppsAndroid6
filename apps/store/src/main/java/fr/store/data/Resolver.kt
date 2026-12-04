package fr.store.data

/** État d'une app du catalogue sur ce téléphone. */
enum class State {
    /** Pas installée, une version est disponible. */
    NOT_INSTALLED,
    /** Installée et à jour. */
    UP_TO_DATE,
    /** Une version plus récente est disponible. */
    UPDATE,
    /** La version installée a été retirée et aucune version plus récente n'existe encore. */
    WITHDRAWN,
    /** Aucune version utilisable : Android trop ancien, ou seulement des bêtas en canal stable. */
    UNAVAILABLE,
}

data class Entry(val app: CatalogApp, val installed: Long?, val installedName: String?, val best: Release?, val state: State) {
    val pkg get() = app.pkg
    val installedRelease get() = app.releases.firstOrNull { it.versionCode == installed }
}

/** Choix de la version à proposer. Kotlin pur, testé sur JVM. */
object Resolver {
    fun visible(r: Release, channel: String) = channel == Catalog.BETA || r.channel == Catalog.STABLE

    /**
     * Plus haute version non retirée, du canal choisi, compatible avec ce téléphone. [abis] : les
     * processeurs du téléphone par ordre de préférence (Build.SUPPORTED_ABIS) ; vide = sans filtre.
     */
    fun best(app: CatalogApp, channel: String, sdk: Int, abis: List<String> = emptyList()): Release? {
        fun rank(r: Release) = if (r.abi == null) abis.size else abis.indexOf(r.abi)
        return app.releases
            .filter { !it.withdrawn && visible(it, channel) && it.minSdk <= sdk }
            .filter { it.abi == null || abis.isEmpty() || it.abi in abis }
            .sortedWith(compareByDescending<Release> { it.versionCode }.thenBy { rank(it) })
            .firstOrNull()
    }

    fun entry(
        app: CatalogApp,
        channel: String,
        sdk: Int,
        installed: Long?,
        installedName: String? = null,
        abis: List<String> = emptyList(),
    ): Entry {
        val best = best(app, channel, sdk, abis)
        val withdrawn = installed != null && app.releases.any { it.versionCode == installed && it.withdrawn }
        val state = when {
            installed == null -> if (best != null) State.NOT_INSTALLED else State.UNAVAILABLE
            best != null && best.versionCode > installed -> State.UPDATE
            withdrawn -> State.WITHDRAWN
            else -> State.UP_TO_DATE
        }
        return Entry(app, installed, installedName, best, state)
    }

    fun updates(entries: List<Entry>) = entries.filter { it.state == State.UPDATE }

    const val OTHERS = "Autres"

    /**
     * Apps rangées par catégorie : dans l'ordre de [order] (celui du catalogue), puis les catégories
     * inconnues par ordre alphabétique, et « Autres » (sans catégorie) à la fin. Apps par nom.
     */
    fun sections(entries: List<Entry>, order: List<String>): List<Pair<String, List<Entry>>> {
        val groups = entries.groupBy { it.app.category.ifBlank { OTHERS } }
        val rank = { c: String -> order.indexOf(c).let { if (it >= 0) it else if (c == OTHERS) Int.MAX_VALUE else order.size } }
        return groups.keys.sortedWith(compareBy<String>(rank).thenBy { it.lowercase() })
            .map { c -> c to groups.getValue(c).sortedBy { it.app.name.lowercase() } }
    }
}
