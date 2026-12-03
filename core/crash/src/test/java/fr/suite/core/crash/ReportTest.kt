package fr.suite.core.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {
    @Test
    fun noMessagesInTrace() {
        val t = IllegalStateException("Échec d'envoi au 06 12 34 56 78", RuntimeException("Jean Dupont"))
        val lines = Report.trace(t)
        assertEquals("java.lang.IllegalStateException", lines.first())
        assertTrue(lines.any { it == "Caused by: java.lang.RuntimeException" })
        assertFalse(lines.any { "06 12" in it || "Jean" in it })
    }

    @Test
    fun traceIsBounded() {
        fun deep(n: Int): Nothing = if (n == 0) throw Error() else deep(n - 1)
        val t = runCatching { deep(500) }.exceptionOrNull()!!
        assertTrue(Report.trace(t).size <= Report.MAX_FRAMES)
    }

    @Test
    fun json() {
        val j = Report.build("fr.contacts", "1.0 (abc)", 12, 23, "Crosscall TREKKER", "main", 1L, NullPointerException("x"))
        assertEquals("fr.contacts", j.getString("package"))
        assertEquals(12L, j.getLong("versionCode"))
        assertEquals("java.lang.NullPointerException", j.getString("exception"))
        assertFalse(j.toString().contains("\"x\""))
    }
}
