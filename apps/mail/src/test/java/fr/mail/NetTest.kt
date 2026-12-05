package fr.mail

import fr.mail.mime.Layout
import fr.mail.net.Autoconfig
import fr.mail.net.Imap
import fr.mail.net.ImapParse
import fr.mail.net.Login
import fr.mail.net.OAuth
import fr.mail.net.Provider
import fr.mail.net.Security
import fr.mail.net.V
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetTest {
    @Test fun values() {
        val v = ImapParse.values("* 3 FETCH (UID 42 FLAGS (\\Seen \\Flagged) BODY[HEADER.FIELDS (SUBJECT DATE)] {13}\r\nSubject: é\r\n RFC822.SIZE 99 X NIL)".toByteArray(), 2)
        assertEquals("3", v[0].str)
        assertEquals("FETCH", v[1].str)
        val items = ImapParse.fetchItems(v[2].list)
        assertEquals("42", items["UID"]!!.str)
        assertEquals(listOf("\\Seen", "\\Flagged"), items["FLAGS"]!!.list.map { it.str })
        assertEquals("Subject: é\r\n", items["BODY[HEADER.FIELDS (SUBJECT DATE)]"]!!.str)
        assertEquals("99", items["RFC822.SIZE"]!!.str)
        assertEquals(V.Nil, items["X"])
        val partial = ImapParse.fetchItems(ImapParse.values("(UID 1 BODY[1]<0> \"a\\\"b\")".toByteArray())[0].list)
        assertEquals("a\"b", partial["BODY[1]"]!!.str)
        assertEquals("UIDVALIDITY" to "1234", ImapParse.code("OK [UIDVALIDITY 1234] UIDs valid"))
    }

    @Test fun folders() {
        assertEquals("Éléments envoyés", ImapParse.decodeFolder("&AMk-l&AOk-ments envoy&AOk-s"))
        assertEquals("&AMk-l&AOk-ments envoy&AOk-s", ImapParse.encodeFolder("Éléments envoyés"))
        assertEquals("A&B", ImapParse.decodeFolder("A&-B"))
        assertEquals("A&-B", ImapParse.encodeFolder("A&B"))
        assertEquals("日本語", ImapParse.decodeFolder(ImapParse.encodeFolder("日本語")))
        assertEquals("1:3,5,7:8", Imap.set(listOf(8, 1, 2, 3, 5, 7)))
    }

    @Test fun bodyStructure() {
        val bs = "(((\"TEXT\" \"PLAIN\" (\"CHARSET\" \"utf-8\") NIL NIL \"QUOTED-PRINTABLE\" 120 4 NIL NIL NIL)" +
            "(\"TEXT\" \"HTML\" (\"CHARSET\" \"utf-8\") NIL NIL \"7BIT\" 300 10 NIL NIL NIL) \"ALTERNATIVE\" (\"BOUNDARY\" \"b\") NIL NIL)" +
            "(\"APPLICATION\" \"PDF\" (\"NAME\" \"a.pdf\") NIL NIL \"BASE64\" 5000 NIL (\"ATTACHMENT\" (\"FILENAME*\" \"UTF-8''%C3%A9t%C3%A9.pdf\")) NIL)" +
            "(\"IMAGE\" \"PNG\" NIL \"<img1@x>\" NIL \"BASE64\" 800 NIL (\"INLINE\" NIL) NIL) \"MIXED\" (\"BOUNDARY\" \"a\") NIL NIL)"
        val root = ImapParse.structure(ImapParse.values(bs.toByteArray())[0])
        val l = Layout.of(root)
        assertEquals("1.1", l.text!!.id)
        assertEquals("quoted-printable", l.text!!.encoding)
        assertEquals("1.2", l.html!!.id)
        assertEquals(listOf("été.pdf"), l.attachments.map { it.name })
        assertEquals(listOf("img1@x"), l.inline.map { it.cid })
        val single = ImapParse.structure(ImapParse.values("(\"TEXT\" \"PLAIN\" (\"CHARSET\" \"iso-8859-1\") NIL NIL \"8BIT\" 10 1 NIL NIL NIL)".toByteArray())[0])
        val sl = Layout.of(single)
        assertEquals("1", sl.text!!.id)
        assertEquals("iso-8859-1", sl.text!!.charset)
    }

    @Test fun auth() {
        assertEquals("dXNlcj1hQGIuYwFhdXRoPUJlYXJlciB0b2sBAQ==", Login.Token("a@b.c", "tok").xoauth2())
        assertEquals("AGFAYi5jAHB3", Login.Password("a@b.c", "pw").plain())
        // Exemple de la RFC 7636
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", OAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val t = OAuth.parse("{\"access_token\":\"A\",\"expires_in\":3599,\"token_type\":\"Bearer\"}", "R", 1000)
        assertEquals("A", t.access)
        assertEquals("R", t.refresh)
        assertEquals(1000 + 3599_000L, t.expiresAt)
        assertEquals("invalid_grant", OAuth.error("{\"error\":\"invalid_grant\"}"))
        val url = OAuth(Provider.GOOGLE, "id", "x:/cb").authorize("a@gmail.com", "v", "s")
        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?client_id=id&redirect_uri=x%3A%2Fcb"))
        assertTrue(url.contains("scope=https%3A%2F%2Fmail.google.com%2F"))
    }

    @Test fun autoconfig() {
        val g = Autoconfig.known("Marie@GMail.com ")!!
        assertEquals("imap.gmail.com", g.imapHost)
        assertEquals(Provider.GOOGLE, g.provider)
        assertTrue(g.savesSent)
        assertEquals(Security.STARTTLS, Autoconfig.known("a@hotmail.fr")!!.smtpSec)
        assertNull(Autoconfig.known("a@inconnu.example"))
        val xml = """<clientConfig version="1.1"><emailProvider id="ex.fr">
            <incomingServer type="pop3"><hostname>pop.ex.fr</hostname><port>995</port><socketType>SSL</socketType><username>%EMAILADDRESS%</username></incomingServer>
            <incomingServer type="imap"><hostname>imap.ex.fr</hostname><port>143</port><socketType>plain</socketType><username>%EMAILADDRESS%</username></incomingServer>
            <incomingServer type="imap"><hostname>imap.ex.fr</hostname><port>993</port><socketType>SSL</socketType><username>%EMAILLOCALPART%</username></incomingServer>
            <outgoingServer type="smtp"><hostname>smtp.%EMAILDOMAIN%</hostname><port>587</port><socketType>STARTTLS</socketType><username>%EMAILADDRESS%</username></outgoingServer>
            </emailProvider></clientConfig>"""
        val s = Autoconfig.parse(xml, "marie@ex.fr")!!
        assertEquals("imap.ex.fr", s.imapHost)
        assertEquals(993, s.imapPort)
        assertEquals(Security.SSL, s.imapSec)
        assertEquals("marie", s.user)
        assertEquals("smtp.ex.fr", s.smtpHost)
        assertEquals(Security.STARTTLS, s.smtpSec)
    }
}
