package fr.messages

import fr.messages.mms.Pdu
import fr.messages.mms.PduEncoder
import fr.messages.mms.PduParser
import fr.messages.mms.PduPart
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PduTest {
    private fun bytes(vararg parts: Any): ByteArray {
        val o = ByteArrayOutputStream()
        for (p in parts) when (p) {
            is Int -> o.write(p)
            is String -> o.write(p.toByteArray())
            is ByteArray -> o.write(p)
        }
        return o.toByteArray()
    }

    /** Avis de MMS tel qu'envoyé par un opérateur (octets écrits à la main d'après la norme). */
    @Test fun avisDeMms() {
        val from = "+33612345678/TYPE=PLMN"
        val data = bytes(
            0x8C, 0x82,
            0x98, "T123abc", 0,
            0x8D, 0x92,
            0x89, from.length + 2, 0x80, from, 0,
            0x8A, 0x80,
            0x8E, 0x02, 0x0B, 0xB8,
            0x88, 0x05, 0x81, 0x03, 0x03, 0xF4, 0x80,
            0x83, "http://mms.example.fr/abc", 0,
        )
        val p = PduParser.parse(data)
        assertEquals(Pdu.NOTIFICATION_IND, p.type)
        assertEquals("T123abc", p.transactionId)
        assertEquals("+33612345678", p.from)
        assertEquals(3000L, p.messageSize)
        assertEquals(259200L, p.expiry)
        assertEquals("http://mms.example.fr/abc", p.contentLocation)
    }

    /** Message téléchargé, encodé à la main : sujet, une partie texte UTF-8 avec Content-ID entre guillemets. */
    @Test fun messageTelechargeEcritALaMain() {
        val text = "Bonjour é".toByteArray(Charsets.UTF_8)
        val ct = bytes(0x83, 0x81, 0xEA) // text/plain ; charset=utf-8
        val headers = bytes(ct.size, ct, 0xC0, 0x22, "<t1>", 0, 0x8E, "t.txt", 0)
        val related = bytes(0xB3, 0x8A, "<smil>", 0, 0x89, "application/smil", 0)
        val from = "+33600000000/TYPE=PLMN"
        val data = bytes(
            0x8C, 0x84, 0x98, "t1", 0, 0x8D, 0x92,
            0x85, 0x04, 0x65, 0x00, 0x00, 0x00,
            0x89, from.length + 2, 0x80, from, 0,
            0x97, "+33611111111/TYPE=PLMN", 0,
            0x97, "+33622222222/TYPE=PLMN", 0,
            0x96, "Salut", 0,
            "X-Inconnu", 0, "valeur", 0,
            0x84, related.size, related,
            0x01, headers.size, text.size, headers, text,
        )
        val p = PduParser.parse(data)
        assertEquals(Pdu.RETRIEVE_CONF, p.type)
        assertEquals(0x65000000L, p.date)
        assertEquals("+33600000000", p.from)
        assertEquals(listOf("+33611111111", "+33622222222"), p.to)
        assertEquals("Salut", p.subject)
        assertEquals(Pdu.MULTIPART_RELATED, p.contentType)
        val part = p.parts.single()
        assertEquals("text/plain", part.contentType)
        assertEquals("t1", part.contentId)
        assertEquals("t.txt", part.contentLocation)
        assertEquals("Bonjour é", part.text)
    }

    @Test fun envoiAllerRetour() {
        val jpeg = ByteArray(5000) { (it * 7).toByte() }
        val media = PduPart("image/jpeg", jpeg, "image1.jpg", "image1", "image1.jpg")
        val text = PduPart.text("Coucou, ça va ? 😀")
        val parts = listOf(PduEncoder.smil(listOf(media, text)), media, text)
        val bytes = PduEncoder.sendReq(listOf("+33611111111", "0622222222", "ami@example.fr"), parts, "Tabc", 1_700_000_000, "Été", deliveryReport = true)
        val p = PduParser.parse(bytes)
        assertEquals(Pdu.SEND_REQ, p.type)
        assertEquals("Tabc", p.transactionId)
        assertEquals(Pdu.VERSION_1_2, p.version)
        assertEquals(1_700_000_000L, p.date)
        assertNull(p.from)
        assertEquals(listOf("+33611111111", "0622222222", "ami@example.fr"), p.to)
        assertEquals("Été", p.subject)
        assertTrue(p.deliveryReport)
        assertEquals(3, p.parts.size)
        assertTrue(p.parts[0].isSmil)
        assertTrue(p.parts[0].text.contains("<img src=\"image1.jpg\""))
        assertEquals("image/jpeg", p.parts[1].contentType)
        assertEquals("image1", p.parts[1].contentId)
        assertEquals("image1.jpg", p.parts[1].name)
        assertArrayEquals(jpeg, p.parts[1].data)
        assertEquals("Coucou, ça va ? 😀", p.parts[2].text)
    }

    /** Les longueurs ≥ 31 et ≥ 128 octets (uintvar sur plusieurs octets) sont bien gérées. */
    @Test fun grandesLongueurs() {
        val long = "x".repeat(70_000)
        val p = PduParser.parse(
            PduEncoder.encode(
                Pdu(Pdu.RETRIEVE_CONF, "t", from = "+33600000000", subject = "é".repeat(40), contentType = Pdu.MULTIPART_RELATED, parts = listOf(PduPart.text(long)))
            )
        )
        assertEquals("+33600000000", p.from)
        assertEquals("é".repeat(40), p.subject)
        assertEquals(long, p.parts.single().text)
    }

    @Test fun accuseDeTelechargement() {
        val p = PduParser.parse(PduEncoder.notifyRespInd("T42"))
        assertEquals(Pdu.NOTIFYRESP_IND, p.type)
        assertEquals("T42", p.transactionId)
        assertEquals(Pdu.STATUS_RETRIEVED, p.status)
        // Type, identifiant puis version : l'ordre imposé par la norme.
        val raw = PduEncoder.notifyRespInd("T42")
        assertEquals(0x8C, raw[0].toInt() and 0xFF)
        assertEquals(0x98, raw[2].toInt() and 0xFF)
    }

    @Test fun reponseDEnvoi() {
        val p = PduParser.parse(PduEncoder.encode(Pdu(Pdu.SEND_CONF, "T1", responseStatus = Pdu.RESPONSE_OK, messageId = "mid-1")))
        assertEquals(Pdu.SEND_CONF, p.type)
        assertEquals(Pdu.RESPONSE_OK, p.responseStatus)
        assertEquals("mid-1", p.messageId)
    }
}
