package fr.epure.launcher

import fr.epure.launcher.data.LauncherState
import fr.epure.launcher.data.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherStateTest {
    private val a = "com.a/.Main"
    private val b = "com.b/.Main"
    private val c = "com.c/.Main"
    private val c2 = "com.c/.Other"
    private val cap = 20

    private fun roundTrip(s: LauncherState) = LauncherState().apply {
        decode(s.encodeHome(), s.encodePending(), s.encodeRenames(), s.encodeHidden())
    }

    @Test fun settingsReplacedBySuiteSettings() {
        val s = LauncherState()
        s.place("com.android.settings/.Settings", Slot.Home(3), cap)
        val reg = "fr.reglages/.MainActivity"
        assertTrue(s.replacePackage("com.android.settings", reg))
        assertEquals(mapOf(3 to reg), s.home)
        assertFalse(s.replacePackage("com.android.settings", reg))
    }

    @Test fun settingsRemovedWhenSuiteSettingsAlreadyPlaced() {
        val s = LauncherState()
        val reg = "fr.reglages/.MainActivity"
        s.place(reg, Slot.Home(0), cap)
        s.place("com.android.settings/.Settings", Slot.Home(5), cap)
        assertTrue(s.replacePackage("com.android.settings", reg))
        assertEquals(mapOf(0 to reg), s.home)
    }

    @Test fun addToHomeFillsFirstFreeCellOnce() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(b, Slot.Home(2), cap)
        assertTrue(s.addToHome(c, cap))
        assertEquals(c, s.home[1])
        assertTrue(s.addToHome(c, cap))
        assertEquals(3, s.home.size)
    }

    @Test fun moveToEmptyCellLeavesGap() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(a, Slot.Home(7), cap)
        assertEquals(mapOf(7 to a), s.home)
    }

    @Test fun moveOntoOccupiedCellSwaps() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(b, Slot.Home(5), cap)
        s.place(a, Slot.Home(5), cap)
        assertEquals(mapOf(0 to b, 5 to a), s.home)
    }

    @Test fun drawerOntoOccupiedHomeCellPushesOccupantToFreeCell() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(b, Slot.Home(0), cap) // b vient du tiroir
        assertEquals(b, s.home[0])
        assertEquals(a, s.home[1])
    }

    @Test fun fullHomeRefusesNewAppWithoutChange() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), 2)
        s.place(b, Slot.Home(1), 2)
        assertFalse(s.place(c, Slot.Home(0), 2))
        assertFalse(s.addToHome(c, 2))
        assertEquals(mapOf(0 to a, 1 to b), s.home)
        assertFalse(s.place(c, Slot.Home(5), 2)) // hors de la grille
    }

    @Test fun pendingAppsGoToFreeCellsOnceAndSkipPlacedOnes() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(b, Slot.Home(2), cap)
        s.pending.addAll(listOf(c, a, c2))
        assertTrue(s.flushPending(cap))
        assertEquals(mapOf(0 to a, 1 to c, 2 to b, 3 to c2), s.home)
        assertTrue(s.pending.isEmpty())
        assertFalse(s.flushPending(cap))
    }

    @Test fun pendingAppsBeyondCapacityStayInDrawer() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), 2)
        s.pending.addAll(listOf(b, c))
        assertTrue(s.flushPending(2))
        assertEquals(mapOf(0 to a, 1 to b), s.home)
        assertNull(s.locate(c))
    }

    @Test fun oldDockIsMigratedToHome() {
        // Ancien format : 4 lignes, une par emplacement du dock, vides si libres.
        val r = LauncherState().apply { decode("0\t$a", "$b\n\n$c\n", null, null) }
        assertEquals(listOf(b, c), r.pending)
        r.flushPending(cap)
        assertEquals(mapOf(0 to a, 1 to b, 2 to c), r.home)
    }

    @Test fun removeClearsHome() {
        val s = LauncherState()
        s.place(a, Slot.Home(4), cap)
        s.remove(a)
        assertNull(s.locate(a))
    }

    @Test fun changeColumnsKeepsRowAndColumnWhenPossible() {
        val s = LauncherState()
        s.place(a, Slot.Home(1 * 5 + 2), cap) // rangée 1, colonne 2 (5 colonnes)
        s.place(b, Slot.Home(4), cap) // rangée 0, colonne 4 : n'existe plus à 4 colonnes
        s.restoreColumns(5)
        s.changeColumns(4)
        assertEquals(4, s.columns)
        assertEquals(a, s.home[1 * 4 + 2])
        assertEquals(b, s.home[0]) // première case libre
    }

    @Test fun fitToCapacityBringsBackOutOfGridApps() {
        val s = LauncherState()
        s.place(a, Slot.Home(18), cap)
        assertTrue(s.fitToCapacity(16))
        assertEquals(mapOf(0 to a), s.home)
        assertFalse(s.fitToCapacity(16))
    }

    @Test fun renameBlankOrOriginalClears() {
        val s = LauncherState()
        s.rename(a, "  Cartes\t ")
        assertEquals("Cartes", s.labelFor(a, "Maps"))
        s.rename(a, "Maps", original = "Maps")
        assertEquals("Maps", s.labelFor(a, "Maps"))
        s.rename(a, "X"); s.rename(a, "  ")
        assertTrue(a !in s.renames)
    }

    @Test fun forgetPackageRemovesEveryActivityOfIt() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(c, Slot.Home(1), cap)
        s.pending.addAll(listOf(c2, b))
        s.rename(c, "Truc"); s.hide(c2); s.hide(b)
        s.forgetPackage("com.c")
        assertEquals(mapOf(0 to a), s.home)
        assertEquals(listOf(b), s.pending)
        assertTrue(s.renames.isEmpty())
        assertEquals(setOf(b), s.hidden)
    }

    @Test fun serializationRoundTrip() {
        val s = LauncherState()
        s.place(b, Slot.Home(6), cap); s.place(a, Slot.Home(0), cap)
        s.pending.add(c)
        s.rename(b, "Mon B"); s.hide(c2)
        val r = roundTrip(s)
        assertEquals(s.home, r.home)
        assertEquals(s.pending, r.pending)
        assertEquals(s.renames, r.renames)
        assertEquals(s.hidden, r.hidden)
    }

    @Test fun legacyFavoritesBecomeFirstCells() {
        val r = LauncherState().apply { decode(null, "\n$c\n\n", null, null, legacyFavorites = "$a\n$b\n$c") }
        assertEquals(mapOf(0 to a, 1 to b, 2 to c), r.home)
        // c était aussi dans l'ancien dock : il n'est pas dupliqué sur l'accueil
        r.flushPending(cap)
        assertEquals(mapOf(0 to a, 1 to b, 2 to c), r.home)
    }

    @Test fun decodeEmptyGivesEmptyState() {
        val r = LauncherState().apply { decode(null, null, null, null) }
        assertTrue(r.home.isEmpty())
        assertTrue(r.pending.isEmpty())
    }
}

class FolderTest {
    private val a = "com.a/.Main"
    private val b = "com.b/.Main"
    private val c = "com.c/.Main"
    private val d = "com.d/.Main"
    private val cap = 20

    private fun folderAt(s: LauncherState, cell: Int) = LauncherState.folderIdOf(s.home[cell])!!

    @Test fun dropOnAppCenterCreatesFolderInItsCell() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap)
        s.place(b, Slot.Home(3), cap)
        assertTrue(s.combine(b, 0, cap))
        val id = folderAt(s, 0)
        assertEquals(listOf(a, b), s.folders[id]!!.apps)
        assertNull(s.home[3]) // b a quitté sa case
        assertEquals(Slot.Folder(id), s.locate(b))
        assertEquals("Dossier", s.folders[id]!!.name)
    }

    @Test fun dropOnFolderAddsAppFromDrawerOrHome() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap)
        s.combine(b, 0, cap)
        val id = folderAt(s, 0)
        s.place(c, Slot.Home(0), cap) // c vient du tiroir, lâchée sur le dossier
        s.place(d, Slot.Home(4), cap)
        s.combine(d, 0, cap) // depuis l'accueil
        assertEquals(listOf(a, b, c, d), s.folders[id]!!.apps)
        assertNull(s.home[4])
    }

    @Test fun takingAppsOutDissolvesFolderWithOneLeft() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap)
        s.combine(b, 0, cap)
        s.place(b, Slot.Home(6), cap) // sortie du dossier vers une case vide
        assertEquals(mapOf(0 to a, 6 to b), s.home)
        assertTrue(s.folders.isEmpty())
    }

    @Test fun appFromFolderOntoOccupiedCellPushesOccupant() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap); s.place(c, Slot.Home(2), cap)
        s.combine(b, 0, cap); s.combine(c, 0, cap)
        s.place(d, Slot.Home(5), cap)
        s.place(c, Slot.Home(5), cap) // c sort du dossier sur d
        assertEquals(c, s.home[5])
        assertEquals(d, s.home[1]) // première case libre
        assertEquals(listOf(a, b), s.folders[folderAt(s, 0)]!!.apps)
    }

    @Test fun moveFolderSwapsWithOccupant() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap); s.place(c, Slot.Home(4), cap)
        s.combine(b, 0, cap)
        val id = folderAt(s, 0)
        s.moveFolder(id, 4, cap)
        assertEquals(c, s.home[0])
        assertEquals(id, folderAt(s, 4))
    }

    @Test fun removeAndDissolveFolder() {
        val s = LauncherState()
        listOf(a, b, c).forEachIndexed { i, k -> s.place(k, Slot.Home(i * 2), cap) }
        s.combine(b, 0, cap); s.combine(c, 0, cap)
        val id = folderAt(s, 0)
        s.dissolveFolder(id, cap)
        assertEquals(mapOf(0 to a, 1 to b, 2 to c), s.home)
        s.combine(b, 0, cap)
        s.removeFolder(folderAt(s, 0))
        assertEquals(mapOf(2 to c), s.home)
        assertNull(s.locate(a))
    }

    @Test fun uninstallInsideFolderCleansUp() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap)
        s.combine(b, 0, cap)
        s.forgetPackage("com.b")
        assertEquals(mapOf(0 to a), s.home)
        assertTrue(s.folders.isEmpty())
    }

    @Test fun foldersRoundTripAndRename() {
        val s = LauncherState()
        s.place(a, Slot.Home(0), cap); s.place(b, Slot.Home(1), cap); s.place(c, Slot.Home(2), cap)
        s.combine(b, 0, cap); s.combine(c, 0, cap)
        val id = folderAt(s, 0)
        s.renameFolder(id, " Outils\t")
        val r = LauncherState().apply {
            decode(s.encodeHome(), null, null, null, folders = s.encodeFolders())
        }
        assertEquals("Outils", r.folders[id]!!.name)
        assertEquals(listOf(a, b, c), r.folders[id]!!.apps)
        assertEquals(s.home, r.home)
        s.renameFolder(id, "  ")
        assertEquals("Dossier", s.folders[id]!!.name)
    }

    @Test fun decodeDropsOrphansAndDuplicates() {
        val r = LauncherState().apply {
            decode("0\tfolder:1\n1\tfolder:9\n2\t$a", "$d\n\n\n", null, null, folders = "1\tX\t$a,$b,$b,$c,$d\n2\tY\t$c")
        }
        // dossier 9 inexistant retiré ; dossier 2 non référencé supprimé ; a (accueil) et doublon de b sortis du dossier 1
        assertEquals(setOf("1"), r.folders.keys)
        assertEquals(listOf(b, c, d), r.folders["1"]!!.apps)
        assertEquals(mapOf(0 to "folder:1", 2 to a), r.home)
    }

    // --- Accueil sans tiroir ---

    @Test fun arrangePutsEveryVisibleAppOnHome() {
        val st = LauncherState()
        st.home[1] = "b"
        st.hide("h")
        assertTrue(st.arrange(listOf("a", "b", "c", "h"), 8))
        assertEquals(mapOf(0 to "a", 1 to "b", 2 to "c"), st.home.toMap())
        assertFalse(st.arrange(listOf("a", "b", "c", "h"), 8))
    }

    @Test fun hideRemovesFromHomeAndUnhidePutsBack() {
        val st = LauncherState()
        st.arrange(listOf("a", "b"), 8)
        st.hide("a")
        assertEquals(mapOf(1 to "b"), st.home.toMap())
        st.unhide("a")
        st.arrange(listOf("a", "b"), 8)
        assertEquals(mapOf(0 to "a", 1 to "b"), st.home.toMap())
    }

    @Test fun appsInFoldersAreNotDuplicated() {
        val st = LauncherState()
        st.arrange(listOf("a", "b", "c"), 8)
        st.combine("c", 0, 8)
        assertFalse(st.arrange(listOf("a", "b", "c"), 8))
        assertEquals(2, st.home.size)
    }

    @Test fun pagesGrowAndCompact() {
        val st = LauncherState()
        st.arrange((1..5).map { "a$it" }, 100)
        assertEquals(2, st.pageCount(4))
        assertEquals(1, st.pageCount(8))
        assertEquals(2, st.pageCount(5, incoming = 1))
        // Page 1 vidée : la page 2 remonte.
        st.home.clear()
        st.home[0] = "x"; st.home[9] = "y"
        assertTrue(st.compactPages(4))
        assertEquals(mapOf(0 to "x", 5 to "y"), st.home.toMap())
        assertFalse(st.compactPages(4))
    }

    @Test fun twoToFiveColumnsWithMatchingIconSize() {
        val st = LauncherState()
        st.arrange((1..8).map { "a$it" }, 100) // 2 rangées de 4
        st.changeColumns(2)
        assertEquals(2, st.columns)
        // Rangée 0 : a1 a2 ; rangée 1 : a5 a6 ; les autres vont dans les cases libres suivantes.
        assertEquals("a1", st.home[0]); assertEquals("a2", st.home[1])
        assertEquals("a5", st.home[2]); assertEquals("a6", st.home[3])
        assertEquals(8, st.home.size)
        assertEquals(72, st.iconDp)
        st.largeIcons = true
        assertEquals(84, st.iconDp)
        st.changeColumns(3)
        assertEquals(72, st.iconDp)
        st.changeColumns(1)
        assertEquals(2, st.columns)
        st.restoreColumns(9)
        assertEquals(5, st.columns)
    }
}
