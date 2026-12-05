package fr.photo

import fr.photo.data.Flash
import fr.photo.data.Fmt
import fr.photo.data.Qr
import fr.photo.data.QrContent
import fr.photo.data.Ratio
import fr.photo.data.Timer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class LogicTest {
    @Test fun urls() {
        assertEquals(QrContent.Url("https://exemple.fr/a?b=1", "https://exemple.fr/a?b=1"), Qr.parse(" https://exemple.fr/a?b=1 "))
        assertEquals("https://www.exemple.fr", (Qr.parse("www.exemple.fr") as QrContent.Url).url)
        assertTrue(Qr.parse("www. pas un lien") is QrContent.Text)
    }

    @Test fun wifi() {
        val w = Qr.parse("WIFI:T:WPA;S:Ma\\;Box;P:mot\\:de\\\\passe;H:true;;") as QrContent.Wifi
        assertEquals("Ma;Box", w.ssid)
        assertEquals("mot:de\\passe", w.password)
        assertEquals(QrContent.Wifi.Security.WPA, w.security)
        assertTrue(w.hidden)
        val open = Qr.parse("WIFI:S:\"Café\";T:nopass;P:;;") as QrContent.Wifi
        assertEquals("Café", open.ssid)
        assertEquals(QrContent.Wifi.Security.OPEN, open.security)
        assertEquals(QrContent.Wifi.Security.WEP, (Qr.parse("WIFI:T:WEP;S:x;P:12345;;") as QrContent.Wifi).security)
        assertTrue(Qr.parse("WIFI:T:WPA;P:x;;") is QrContent.Text) // sans nom
    }

    @Test fun phoneSmsMail() {
        assertEquals("+33612345678", (Qr.parse("tel:+33612345678") as QrContent.Phone).number)
        val sms = Qr.parse("SMSTO:0612345678:Bonjour : ça va") as QrContent.Sms
        assertEquals("0612345678", sms.number)
        assertEquals("Bonjour : ça va", sms.body)
        assertEquals("Salut", (Qr.parse("sms:0612?body=Salut") as QrContent.Sms).body)
        val m = Qr.parse("mailto:a@b.fr?subject=Bonjour%20%C3%A0%20toi&body=Un+mot") as QrContent.Email
        assertEquals("a@b.fr", m.to)
        assertEquals("Bonjour à toi", m.subject)
        assertEquals("Un mot", m.body)
        val mm = Qr.parse("MATMSG:TO:a@b.fr;SUB:Objet;BODY:Texte;;") as QrContent.Email
        assertEquals(listOf("a@b.fr", "Objet", "Texte"), listOf(mm.to, mm.subject, mm.body))
    }

    @Test fun geo() {
        val g = Qr.parse("geo:48.8584,2.2945?q=Tour%20Eiffel") as QrContent.Geo
        assertEquals(48.8584, g.lat, 1e-9)
        assertEquals(2.2945, g.lon, 1e-9)
        assertEquals("Tour Eiffel", g.query)
        assertTrue(Qr.parse("geo:100,2") is QrContent.Text)
    }

    @Test fun contacts() {
        val v = Qr.parse("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Dupont;Marie;;;\r\nFN:Marie Dupont\r\nTEL;TYPE=CELL:+33 6 12\r\nEMAIL:marie@x.fr\r\nORG:Atelier;Bois\r\nEND:VCARD") as QrContent.Contact
        assertEquals("Marie Dupont", v.name)
        assertEquals(listOf("+33 6 12"), v.phones)
        assertEquals(listOf("marie@x.fr"), v.emails)
        assertEquals("Atelier", v.org)
        val noFn = Qr.parse("BEGIN:VCARD\nN:Martin;Paul\nEND:VCARD") as QrContent.Contact
        assertEquals("Paul Martin", noFn.name)
        val me = Qr.parse("MECARD:N:Dupont,Marie;TEL:0612;TEL:0102;EMAIL:m@x.fr;;") as QrContent.Contact
        assertEquals("Marie Dupont", me.name)
        assertEquals(listOf("0612", "0102"), me.phones)
    }

    @Test fun text() {
        val t = Qr.parse("Juste un texte")
        assertTrue(t is QrContent.Text)
        assertEquals("Texte", t.title)
    }

    @Test fun formats() {
        val ms = Calendar.getInstance().apply { set(2026, 11, 5, 14, 3, 9) }.timeInMillis
        assertEquals("IMG_20261205_140309.jpg", Fmt.name("IMG", ms, "jpg"))
        assertEquals("0:05", Fmt.duration(5_400))
        assertEquals("12:34", Fmt.duration(754_000))
        assertEquals("1:02:03", Fmt.duration(3_723_000))
        assertEquals("1×", Fmt.zoom(1f))
        assertEquals("1,5×", Fmt.zoom(1.52f))
        assertEquals("10×", Fmt.zoom(10.04f))
        assertEquals("0", Fmt.ev(0.01f))
        assertEquals("+0,7", Fmt.ev(0.67f))
        assertEquals("−1", Fmt.ev(-1f))
        assertEquals(Ratio.R16_9, Ratio.R4_3.next())
        assertEquals(Ratio.R4_3, Ratio.R1_1.next())
        assertEquals(Flash.ON, Flash.AUTO.next())
        assertEquals(3, Timer.next(0))
        assertEquals(0, Timer.next(10))
    }
}
