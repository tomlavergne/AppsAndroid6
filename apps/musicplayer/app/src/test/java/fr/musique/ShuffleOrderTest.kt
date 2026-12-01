package fr.musique

import androidx.media3.common.C
import fr.musique.player.QueueShuffleOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

class ShuffleOrderTest {
    private fun QueueShuffleOrder.walk(): List<Int> {
        val out = mutableListOf<Int>()
        var i = firstIndex
        while (i != C.INDEX_UNSET) { out += i; i = getNextIndex(i) }
        return out
    }

    @Test fun commenceParLeTitreEnCours() {
        val o = QueueShuffleOrder.startingWith(7, 20, Random(1))
        val walk = o.walk()
        assertEquals(7, walk.first())
        assertEquals((0 until 20).toSet(), walk.toSet())
        assertEquals(20, walk.size)
    }

    @Test fun lireEnsuiteSePlaceApresLeTitreEnCours() {
        val o = QueueShuffleOrder.startingWith(3, 10, Random(2))
        // « Lire ensuite » : insertion de 2 titres à l'index 4 (juste après le titre 3 dans la liste)
        val n = o.cloneAndInsert(4, 2) as QueueShuffleOrder
        val walk = n.walk()
        assertEquals(listOf(3, 4, 5), walk.take(3))
        assertEquals((0 until 12).toSet(), walk.toSet())
    }

    @Test fun suppressionDecaleLesIndex() {
        val o = QueueShuffleOrder.startingWith(0, 6, Random(3))
        val n = o.cloneAndRemove(2, 4) as QueueShuffleOrder
        val walk = n.walk()
        assertEquals(4, walk.size)
        assertEquals((0 until 4).toSet(), walk.toSet())
        assertEquals(0, walk.first())
        // l'ordre relatif des restants est conservé
        val expected = o.walk().filter { it < 2 || it >= 4 }.map { if (it >= 4) it - 2 else it }
        assertEquals(expected, walk)
    }

    @Test fun precedentEtSuivantCoherents() {
        val o = QueueShuffleOrder.startingWith(5, 15, Random(4))
        val walk = o.walk()
        for (k in 1 until walk.size) assertEquals(walk[k - 1], o.getPreviousIndex(walk[k]))
        assertEquals(walk.last(), o.lastIndex)
        assertEquals(C.INDEX_UNSET, o.getPreviousIndex(walk.first()))
    }
}
