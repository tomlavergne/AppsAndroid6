package fr.carte.data

/** Un point de l'itinéraire. [mine] : « Ma position », lue au moment du calcul. */
data class Stop(val name: String, val lat: Double, val lon: Double, val mine: Boolean = false) {
    companion object {
        fun mine() = Stop(MY_POSITION, 0.0, 0.0, mine = true)
        const val MY_POSITION = "Ma position"
    }
}

/**
 * Les points d'un itinéraire : départ (A), étapes (1, 2…), arrivée (B). Un emplacement null reste
 * à choisir. Kotlin pur, testé.
 */
class Plan {
    private val list = ArrayList<Stop?>()
    val stops: List<Stop?> get() = list

    val active get() = list.isNotEmpty()
    val size get() = list.size
    val complete get() = list.size >= 2 && list.all { it != null }
    val canAdd get() = list.size < MAX

    fun start(from: Stop?, to: Stop?) {
        list.clear(); list += from; list += to
    }

    fun clear() = list.clear()

    /** Pour garder le plan quand l'écran est recréé (rotation, changement de carte). */
    fun save(): ArrayList<String> = ArrayList(list.map { s -> s?.let { "${if (it.mine) 1 else 0}\t${it.lat}\t${it.lon}\t${it.name}" } ?: "" })

    fun restore(saved: List<String>) {
        list.clear()
        saved.forEach { line ->
            val f = line.split('\t', limit = 4)
            list += if (f.size < 4) null else Stop(f[3], f[1].toDouble(), f[2].toDouble(), mine = f[0] == "1")
        }
        if (list.size == 1) list.clear()
    }

    operator fun get(i: Int) = list.getOrNull(i)

    fun set(i: Int, s: Stop?) { if (i in list.indices) list[i] = s }

    /** Nouvelle étape vide juste avant l'arrivée ; son indice, ou -1 si le plan est plein. */
    fun addVia(): Int {
        if (!active || !canAdd) return -1
        list.add(list.size - 1, null)
        return list.size - 2
    }

    /** Ajoute un point : dans le premier emplacement vide, sinon comme étape avant l'arrivée. */
    fun add(s: Stop): Boolean {
        val empty = list.indexOfFirst { it == null }
        if (empty >= 0) { list[empty] = s; return true }
        val i = addVia()
        if (i < 0) return false
        list[i] = s
        return true
    }

    /** Retire un point ; avec seulement départ et arrivée, l'emplacement est vidé. */
    fun remove(i: Int) {
        if (i !in list.indices) return
        if (list.size > 2) list.removeAt(i) else list[i] = null
    }

    fun move(i: Int, delta: Int) {
        val j = i + delta
        if (i !in list.indices || j !in list.indices) return
        val t = list[i]; list[i] = list[j]; list[j] = t
    }

    fun reverse() = list.reverse()

    /** Pastille : A, 1, 2…, B. */
    fun label(i: Int) = when (i) { 0 -> "A"; list.size - 1 -> "B"; else -> "$i" }

    /** Ce que l'emplacement attend (« le départ », « l'étape 2 », « l'arrivée »). */
    fun role(i: Int) = when (i) { 0 -> "le départ"; list.size - 1 -> "l'arrivée"; else -> "l'étape $i" }

    /** Points (lat, lon), « Ma position » remplacée par [me]. Null s'il manque un point. */
    fun points(me: Pair<Double, Double>?): List<Pair<Double, Double>>? {
        if (!complete) return null
        return list.map { s -> if (s!!.mine) me ?: return null else s.lat to s.lon }
    }

    companion object {
        /** Départ, arrivée et 8 étapes : assez pour une journée, raisonnable pour le serveur. */
        const val MAX = 10
    }
}
