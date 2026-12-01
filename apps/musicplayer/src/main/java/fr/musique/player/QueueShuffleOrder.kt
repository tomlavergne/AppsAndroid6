package fr.musique.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import java.util.Random

/**
 * Ordre aléatoire « à la Spotify » :
 * - [startingWith] met le titre en cours en tête, le reste est mélangé après lui ;
 * - les titres insérés se placent juste après l'élément qui les précède dans la liste. Comme
 *   « Lire ensuite » insère après le titre en cours, ils sont joués juste après lui.
 */
@OptIn(UnstableApi::class)
class QueueShuffleOrder private constructor(
    private val shuffled: IntArray,
    private val random: Random,
) : ShuffleOrder {
    private val position = IntArray(shuffled.size).also { p -> shuffled.forEachIndexed { i, v -> p[v] = i } }

    constructor(length: Int, random: Random = Random()) : this(permutation(length, random), random)

    override fun getLength() = shuffled.size

    override fun getNextIndex(index: Int): Int {
        val p = position[index] + 1
        return if (p < shuffled.size) shuffled[p] else C.INDEX_UNSET
    }

    override fun getPreviousIndex(index: Int): Int {
        val p = position[index] - 1
        return if (p >= 0) shuffled[p] else C.INDEX_UNSET
    }

    override fun getLastIndex() = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.last()
    override fun getFirstIndex() = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.first()

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        if (shuffled.isEmpty()) return QueueShuffleOrder(insertionCount, random)
        val anchorPos = if (insertionIndex > 0) position[insertionIndex - 1] else -1
        val out = IntArray(shuffled.size + insertionCount)
        var o = 0
        fun shift(v: Int) = if (v >= insertionIndex) v + insertionCount else v
        for (i in 0..anchorPos) out[o++] = shift(shuffled[i])
        for (k in 0 until insertionCount) out[o++] = insertionIndex + k
        for (i in anchorPos + 1 until shuffled.size) out[o++] = shift(shuffled[i])
        return QueueShuffleOrder(out, random)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val n = indexToExclusive - indexFrom
        val out = shuffled.filter { it < indexFrom || it >= indexToExclusive }
            .map { if (it >= indexToExclusive) it - n else it }
            .toIntArray()
        return QueueShuffleOrder(out, random)
    }

    override fun cloneAndClear(): ShuffleOrder = QueueShuffleOrder(0, random)

    /** Ordre de lecture complet (pour les tests). */
    fun order(): List<Int> = shuffled.toList()

    companion object {
        fun startingWith(first: Int, length: Int, random: Random = Random()): QueueShuffleOrder {
            if (length == 0) return QueueShuffleOrder(0, random)
            val rest = (0 until length).filter { it != first }.toMutableList()
            rest.shuffle(random)
            return QueueShuffleOrder((listOf(first.coerceIn(0, length - 1)) + rest).toIntArray(), random)
        }

        private fun permutation(n: Int, random: Random): IntArray =
            (0 until n).toMutableList().also { it.shuffle(random) }.toIntArray()
    }
}
