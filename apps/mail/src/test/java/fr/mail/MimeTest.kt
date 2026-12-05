package fr.mail

import fr.mail.mime.Address
import fr.mail.mime.Codec
import fr.mail.mime.Layout
import fr.mail.mime.Mime
import fr.mail.mime.MimeBuilder
import fr.mail.mime.MimeParser
import fr.mail.mime.Outgoing
import fr.mail.mime.Attachment
import fr.mail.mime.Text
import fr.mail.mime.header
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MimeTest {
    @Test fun base64AndQp() {
        assertEquals("aMOpbGxv", Codec.base64("héllo".toByteArray()))
        assertEquals("héllo", String(Codec.unbase64("aMOp\r\nbGxv")))
        assertEquals("Zm8", Codec.base64Url("fo".toByteArray()))
        assertEquals("fo", String(Codec.unbase64("Zm8")))
        assertEquals("été = chaud", String(Codec.unqp("=C3=A9t=C3=A9 =3D chaud"), Charsets.UTF_8))
        assertEquals("ligne coupée", String(Codec.unqp(String("ligne cou=\r\npée".toByteArray(), Charsets.ISO_8859_1)), Charsets.UTF_8))
        val long = "é".repeat(60) + " fin "
        val qp = Codec.qp(long)
        assertTrue(qp.lines().all { it.length <= 76 })
        assertEquals(long, String(Codec.unqp(qp), Charsets.UTF_8))
        assertEquals("a%20b%C3%A9", Codec.urlEncode("a bé"))
        assertEquals("a bé+", Codec.percent("a%20b%C3%A9+"))
    }

    @Test fun encodedWords() {
        assertEquals("été à Paris", Mime.decode("=?UTF-8?Q?=C3=A9t=C3=A9_=C3=A0?= Paris"))
        assertEquals("Réunion", Mime.decode("=?iso-8859-1?q?R=E9union?="))
        // Deux mots voisins : l'espace entre eux disparaît, un caractère coupé en deux est recollé
        assertEquals("ça va", Mime.decode("=?UTF-8?B?w6dh?= =?UTF-8?B?IHZh?="))
        assertEquals("é", Mime.decode("=?UTF-8?Q?=C3?= =?UTF-8?Q?=A9?="))
        assertEquals("Bonjour", Mime.encode("Bonjour"))
        val enc = Mime.encode("Été " + "très long ".repeat(10))
        assertTrue(enc.split(' ').all { it.length <= 75 })
        assertEquals("Été " + "très long ".repeat(10), Mime.decode(enc))
    }

    @Test fun params() {
        val v = Mime.value("text/plain; charset=\"UTF-8\"; format=flowed")
        assertEquals("text/plain", v.value)
        assertEquals("UTF-8", v.params["charset"])
        assertEquals("été.pdf", Mime.value("attachment; filename*=UTF-8''%C3%A9t%C3%A9.pdf").params["filename"])
        assertEquals("très long nom.pdf", Mime.value("attachment; filename*0*=UTF-8''tr%C3%A8s%20long; filename*1=\" nom.pdf\"").params["filename"])
        assertEquals("Facture n°3.pdf", Mime.value("application/pdf; name=\"=?UTF-8?Q?Facture_n=C2=B03.pdf?=\"").params["name"])
        assertEquals("a;b.txt", Mime.value("attachment; filename=\"a;b.txt\"").params["filename"])
    }

    @Test fun addresses() {
        val a = Mime.addresses("\"Dupont, Marie\" <marie@x.fr>, paul@y.fr (Paul Martin), =?UTF-8?Q?L=C3=A9a?= <lea@z.fr>")
        assertEquals(listOf(Address("Dupont, Marie", "marie@x.fr"), Address("Paul Martin", "paul@y.fr"), Address("Léa", "lea@z.fr")), a)
        assertEquals(listOf(Address("", "a@b.c"), Address("", "d@e.f")), Mime.addresses("Équipe: a@b.c, d@e.f;"))
        assertEquals(emptyList<Address>(), Mime.addresses("undisclosed-recipients:;"))
        assertEquals("\"Dupont, Marie\" <marie@x.fr>", Address("Dupont, Marie", "marie@x.fr").header())
        assertEquals("=?UTF-8?B?TMOpYQ==?= <lea@z.fr>", Address("Léa", "lea@z.fr").header())
        assertEquals(listOf("a@b", "c@d"), Mime.ids("<a@b>\r\n <c@d>"))
    }

    @Test fun dates() {
        assertEquals(Mime.daysFromCivil(2026, 12, 5) * 86400_000L + 13 * 3600_000L + 3 * 60_000 + 9000, Mime.date("Sat, 5 Dec 2026 14:03:09 +0100"))
        assertEquals(Mime.date("Sat, 05 Dec 2026 13:03:09 GMT"), Mime.date("5 Dec 2026 08:03:09 -0500 (EST)"))
        assertNull(Mime.date("n'importe quoi"))
        val ms = Mime.date("Sat, 05 Dec 2026 14:03:09 +0100")!!
        assertEquals("Sat, 05 Dec 2026 14:03:09 +0100", Mime.formatDate(ms, 60))
        assertEquals("Thu, 01 Jan 1970 00:00:00 +0000", Mime.formatDate(0, 0))
    }

    private val sample = (
        "From: Alice <alice@x.fr>\r\n" +
            "Subject: =?UTF-8?Q?R=C3=A9union?=\r\n" +
            "Content-Type: multipart/mixed; boundary=\"XX\"\r\n\r\n" +
            "preamble\r\n--XX\r\n" +
            "Content-Type: multipart/alternative; boundary=YY\r\n\r\n" +
            "--YY\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n" +
            "Bonjour =C3=A0 tous\r\n" +
            "--YY\r\nContent-Type: multipart/related; boundary=ZZ\r\n\r\n" +
            "--ZZ\r\nContent-Type: text/html; charset=utf-8\r\n\r\n<p>Bonjour <img src=\"cid:logo@x\"></p>\r\n" +
            "--ZZ\r\nContent-Type: image/png\r\nContent-ID: <logo@x>\r\nContent-Transfer-Encoding: base64\r\n\r\niVBORw==\r\n" +
            "--ZZ--\r\n" +
            "--YY--\r\n" +
            "--XX\r\nContent-Type: application/pdf; name=\"ordre.pdf\"\r\nContent-Disposition: attachment; filename=\"ordre du jour.pdf\"\r\n" +
            "Content-Transfer-Encoding: base64\r\n\r\nJVBERi0=\r\n--XX--\r\n"
        ).toByteArray()

    @Test fun parseMessage() {
        val m = MimeParser.parse(sample)
        assertEquals("Réunion", Mime.decode(m.headers.header("subject")!!))
        val l = Layout.of(m.root)
        assertEquals("1.1", l.text!!.id)
        assertEquals("1.2.1", l.html!!.id)
        assertEquals(listOf("1.2.2"), l.inline.map { it.id })
        assertEquals("logo@x", l.inline[0].cid)
        assertEquals(listOf("ordre du jour.pdf"), l.attachments.map { it.name })
        assertEquals("Bonjour à tous", m.text(l.text!!))
        assertEquals("%PDF-", String(m.bytes(l.attachments[0])))
        // Message simple : une seule partie « 1 »
        val simple = MimeParser.parse("Subject: x\n\nCorps".toByteArray())
        val sl = Layout.of(simple.root)
        assertEquals("1", sl.text!!.id)
        assertEquals("Corps", simple.text(sl.text!!))
    }

    @Test fun buildAndParseBack() {
        val out = Outgoing(
            from = Address("Moi Même", "moi@x.fr"),
            to = listOf(Address("Dupont, Marie", "marie@y.fr")),
            bcc = listOf(Address("", "secret@z.fr")),
            subject = "Compte rendu de la réunion — décembre",
            text = "Bonjour,\n\n.point en début de ligne\nÀ bientôt",
            inReplyTo = "abc@y.fr", references = listOf("r1@y.fr", "abc@y.fr"),
            date = 0, offsetMin = 60, messageId = "id1@x.fr",
        )
        val bytes = MimeBuilder.build(out, listOf(Attachment("été.txt", "text/plain") { "contenu".byteInputStream() }), Random(1))
        val raw = String(bytes, Charsets.UTF_8)
        assertTrue(raw.lines().all { it.length <= 998 })
        assertTrue(!raw.contains("secret@z.fr"))
        assertEquals(listOf("marie@y.fr", "secret@z.fr"), out.recipients)
        val m = MimeParser.parse(bytes)
        assertEquals("Compte rendu de la réunion — décembre", Mime.decode(m.headers.header("subject")!!))
        assertEquals(listOf("r1@y.fr", "abc@y.fr"), Mime.ids(m.headers.header("references")))
        val l = Layout.of(m.root)
        assertEquals("Bonjour,\r\n\r\n.point en début de ligne\r\nÀ bientôt", m.text(l.text!!).trimEnd())
        assertEquals("été.txt", l.attachments.single().name)
        assertEquals("contenu", String(m.bytes(l.attachments.single())))
    }

    @Test fun texts() {
        assertEquals("Titre\n\nUn lien & été\n\n• a\n• b", Text.htmlToText("<html><head><style>p{}</style></head><h1>Titre</h1><p>Un <b>lien</b> &amp; &eacute;t&#233;</p><ul><li>a</li><li>b</li></ul>"))
        assertEquals("Merci pour ton message.", Text.preview("Merci pour ton message.\n\nLe 5 déc. 2026 à 14:03, Alice a écrit :\n> Salut"))
        assertEquals("Ok", Text.preview("Ok\n-- \nSignature"))
        assertEquals("Réunion", Text.baseSubject("RE: Fwd: TR : Re[2]: Réunion"))
        assertEquals("Re: Réunion", Text.replySubject("TR: Réunion"))
        assertEquals("Re: Réunion", Text.replySubject("Re: Réunion"))
        assertEquals("Fwd: Réunion", Text.forwardSubject("Re: Réunion"))
        assertEquals("> a\n>> b", Text.quote("a\n> b\n"))
        val m = Text.mailto("mailto:a@b.fr,c@d.fr?subject=Bonjour%20%C3%A0%20toi&body=Ligne1%0D%0ALigne2&cc=e@f.fr")
        assertEquals(listOf("a@b.fr", "c@d.fr"), m.to)
        assertEquals(listOf("e@f.fr"), m.cc)
        assertEquals("Bonjour à toi", m.subject)
        assertEquals("Ligne1\nLigne2", m.body)
        assertTrue(Text.isEmail("marie.dupont+tag@exemple.fr"))
        assertTrue(!Text.isEmail("marie@exemple"))
        assertTrue(!Text.isEmail("Marie <m@x.fr>"))
    }
}
