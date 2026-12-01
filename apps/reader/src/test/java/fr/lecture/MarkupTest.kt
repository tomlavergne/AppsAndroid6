package fr.lecture

import fr.lecture.epub.Markup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupTest {
    @Test fun decodeLesEntites() {
        assertEquals("a b … é & < ’ &inconnue; &", Markup.decode("a&nbsp;b &hellip; &#233; &amp; &lt; &#x2019; &inconnue; &"))
        // Code Windows-1252 mal déclaré : &#146; est une apostrophe
        assertEquals("l’été", Markup.decode("l&#146;&eacute;t&eacute;"))
    }

    @Test fun texteDuCorpsCommeLeNavigateur() {
        val src = Markup.normalizeNewlines(
            "<html><head><title>T</title><style>p{}</style></head>\r\n<body>\n<p>Un <b>deux</b>&nbsp;trois</p>" +
                "<script>var x = '<p>';</script><!-- commentaire --><pre>\nligne</pre><![CDATA[cache]]></body></html>"
        )
        assertEquals("\nUn deux troisligne", Markup.bodyText(src))
    }

    @Test fun preparationPourLeWebView() {
        val src = "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>T</title>" +
            "<script src=\"x.js\"/><script>alert(1)</script></head><body><a id=\"n1\"/><p>Texte</p><br/><div class=\"c\" /></body></html>"
        val tokens = Markup.tokenize(src, html = true)
        val out = Markup.prepareHtml(src, tokens, "<!--INJ-->")
        assertTrue(out.contains("<head><!--INJ--><title>"))
        assertFalse(out.contains("script"))
        assertTrue(out.contains("<a id=\"n1\"></a>"))
        assertTrue(out.contains("<br/>"))
        assertTrue(out.contains("<div class=\"c\"></div>"))
        // Le texte n'a pas bougé
        assertEquals(Markup.bodyText(src), Markup.bodyText(out.replace("<!--INJ-->", "")))
    }

    @Test fun injectionSansHead() {
        val src = "<html><body><p>x</p></body></html>"
        val out = Markup.prepareHtml(src, Markup.tokenize(src, html = true), "<i>")
        assertEquals("<html><head><i></head><body><p>x</p></body></html>", out)
    }

    @Test fun replieUnCaracterePourUn() {
        val s = "Élève, ÇA va’\n"
        val f = Markup.fold(s)
        assertEquals(s.length, f.length)
        assertEquals("eleve, ca va' ", f)
    }

    @Test fun encodageDeclare() {
        val latin1 = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><p>été</p>".toByteArray(Charsets.ISO_8859_1)
        assertTrue(Markup.decodeBytes(latin1).contains("été"))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "ok".toByteArray()
        assertEquals("ok", Markup.decodeBytes(bom))
    }
}
