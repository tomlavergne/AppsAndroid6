package fr.messages

import fr.messages.data.Backup
import fr.messages.data.Scheduled
import fr.messages.data.Store
import fr.messages.data.StoredFile
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    /** Passe par du texte, comme dans le fichier. */
    private fun reparse(o: JSONObject) = JSONObject(o.toString())

    @Test fun sms() {
        val s = Backup.Sms("+33612345678", "Salut « toi » 😀\nligne 2", 1_700_000_000_123, 1_700_000_000_000, 2, true, 0, 3)
        assertEquals(s, Backup.smsFromJson(reparse(Backup.smsToJson(s))))
    }

    @Test fun mms() {
        val img = ByteArray(3000) { (it % 251).toByte() }
        val m = Backup.Mms(
            box = 1, date = 1_700_000_000, dateSent = 1_699_999_999, read = false, messageType = 132,
            subject = null, messageId = "mid", subId = -1,
            addresses = listOf("+33600000000" to 137, "+33611111111" to 151, "+33622222222" to 151),
            parts = listOf(
                Backup.MmsPart("application/smil", "smil.xml", "smil", "<smil/>", null),
                Backup.MmsPart("image/jpeg", "image1.jpg", null, null, img),
                Backup.MmsPart("text/plain", "text.txt", null, "Coucou", null),
            ),
        )
        val back = Backup.mmsFromJson(reparse(Backup.mmsToJson(m)))
        assertEquals(m.date, back.date)
        assertEquals(m.read, back.read)
        assertNull(back.subject)
        assertEquals("mid", back.messageId)
        assertEquals(m.addresses, back.addresses)
        assertEquals(3, back.parts.size)
        assertArrayEquals(img, back.parts[1].data)
        assertNull(back.parts[2].data)
        assertEquals("Coucou", back.parts[2].text)
        assertEquals("smil", back.parts[0].cid)
    }

    @Test fun etatEtProgrammes() {
        val meta = Backup.Meta("+33600000000;+33611111111", archived = true, pinned = false)
        assertEquals(meta, Backup.metaFromJson(reparse(Backup.metaToJson(meta))))
        val s = Scheduled(7, listOf("+33600000000"), "Bon anniversaire !", emptyList(), 2, 1_800_000_000_000)
        val back = Backup.scheduledFromJson(reparse(Backup.scheduledToJson(s)))
        assertEquals(s.copy(id = 0), back)
    }

    @Test fun piecesJointesProgrammees() {
        val files = listOf(StoredFile("/data/x/1.jpg", "image/jpeg", "photo.jpg"), StoredFile("/data/x/2.mp4", "video/mp4", "vidéo"))
        assertEquals(files, Store.filesFromJson(Store.filesToJson(files)))
        assertEquals(emptyList<StoredFile>(), Store.filesFromJson("pas du json"))
    }
}
