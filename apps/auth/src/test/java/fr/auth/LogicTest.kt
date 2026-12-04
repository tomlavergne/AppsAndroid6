package fr.auth

import fr.auth.data.Account
import fr.auth.data.Algo
import fr.auth.data.Backup
import fr.auth.data.Crypto
import fr.auth.data.Kind
import fr.auth.data.Otp
import fr.auth.data.OtpUri
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogicTest {
    private fun acc(secret: String, algo: Algo = Algo.SHA1, digits: Int = 6, kind: Kind = Kind.TOTP) =
        Account("x", "Service", "alice", secret.toByteArray(), kind, algo, digits, 30)

    @Test fun base32() {
        assertEquals("JBSWY3DPEHPK3PXP", Otp.base32("Hello!Þ­¾ï".toByteArray(Charsets.ISO_8859_1)))
        assertArrayEquals("foobar".toByteArray(), Otp.base32("mzxw 6ytb-oi======"))
        assertEquals(null, Otp.base32("abc1"))
        assertEquals(null, Otp.base32("  "))
    }

    /** Vecteurs de la RFC 6238, annexe B. */
    @Test fun totpRfc6238() {
        val s1 = acc("12345678901234567890", digits = 8)
        val s256 = acc("12345678901234567890123456789012", Algo.SHA256, 8)
        val s512 = acc("1234567890123456789012345678901234567890123456789012345678901234", Algo.SHA512, 8)
        assertEquals("94287082", Otp.code(s1, 59_000))
        assertEquals("46119246", Otp.code(s256, 59_000))
        assertEquals("90693936", Otp.code(s512, 59_000))
        assertEquals("07081804", Otp.code(s1, 1_111_111_109_000))
        assertEquals("65353130", Otp.code(s1, 20_000_000_000_000))
        assertEquals("287082", Otp.code(acc("12345678901234567890"), 59_000))
        assertEquals(1, Otp.remaining(s1, 59_000))
        assertEquals(30, Otp.remaining(s1, 60_000))
        assertEquals("287 082", Otp.spaced("287082"))
        assertEquals("9428 7082", Otp.spaced("94287082"))
    }

    @Test fun steam() {
        val code = Otp.code(acc("12345678901234567890", kind = Kind.STEAM), 59_000)
        assertEquals(5, code.length)
        assertTrue(code.all { it in "23456789BCDFGHJKMNPQRTVWXY" })
        // Même HMAC que le TOTP SHA-1 (valeur tronquée 1094287082) écrite en base 26 « Steam ».
        var v = 1_094_287_082
        val expected = buildString { repeat(5) { append("23456789BCDFGHJKMNPQRTVWXY"[v % 26]); v /= 26 } }
        assertEquals(expected, code)
    }

    @Test fun otpauthLinks() {
        val a = OtpUri.parse("otpauth://totp/Proton:alice%40proton.me?secret=JBSWY3DPEHPK3PXP&issuer=Proton&algorithm=SHA256&digits=8&period=60").single()
        assertEquals("Proton", a.issuer); assertEquals("alice@proton.me", a.name)
        assertEquals(Algo.SHA256, a.algo); assertEquals(8, a.digits); assertEquals(60, a.period)
        val back = OtpUri.parse(OtpUri.build(a)).single()
        assertTrue(back.sameAs(a)); assertEquals(a.issuer, back.issuer); assertEquals(a.name, back.name)

        val b = OtpUri.parse("otpauth://totp/GitHub:bob?secret=jbsw y3dp ehpk 3pxp").single()
        assertEquals("GitHub", b.issuer); assertEquals("bob", b.name); assertEquals(Algo.SHA1, b.algo)

        val steam = OtpUri.parse("otpauth://steam/Steam:carol?secret=JBSWY3DPEHPK3PXP&issuer=Steam").single()
        assertEquals(Kind.STEAM, steam.kind)
        assertEquals(Kind.STEAM, OtpUri.parse(OtpUri.build(steam)).single().kind)
        assertEquals(Kind.STEAM, OtpUri.parse("otpauth://totp/Steam:x?secret=JBSWY3DPEHPK3PXP&encoder=steam").single().kind)

        for (bad in listOf("https://exemple.fr", "otpauth://hotp/X?secret=JBSWY3DPEHPK3PXP&counter=1", "otpauth://totp/X?secret=!!")) {
            try { OtpUri.parse(bad); fail(bad) } catch (_: OtpUri.Invalid) {}
        }
    }

    /** Exemple de QR code de transfert de Google Authenticator. */
    @Test fun googleMigration() {
        val link = "otpauth-migration://offline?data=CjEKCkhlbGxvId6tvu8SGEV4YW1wbGU6YWxpY2VAZ29vZ2xlLmNvbRoHRXhhbXBsZSABKAEwAhABGAEgACjr4JKK%2Bv%2F%2F%2F%2F8B"
        val a = OtpUri.parse(link).single()
        assertEquals("Example", a.issuer)
        assertEquals("alice@google.com", a.name)
        assertEquals("JBSWY3DPEHPK3PXP", Otp.base32(a.secret))

        val many = (1..19).map { Account("$it", "S$it", "u$it", Crypto.randomBytes(20), algo = if (it % 2 == 0) Algo.SHA256 else Algo.SHA1, digits = if (it == 3) 8 else 6) }
        val steam = Account("s", "Steam", "x", Crypto.randomBytes(10), Kind.STEAM)
        val qrs = OtpUri.migration(many + steam, batch = 8)
        assertEquals(3, qrs.size)
        val back = qrs.flatMap { OtpUri.parse(it) }
        assertEquals(19, back.size)
        many.zip(back).forEach { (x, y) -> assertTrue(x.sameAs(y)); assertEquals(x.issuer, y.issuer); assertEquals(x.name, y.name) }
        assertEquals(listOf(steam), OtpUri.notInMigration(many + steam))
    }

    @Test fun base64AndHex() {
        for (n in 0..10) {
            val b = Crypto.randomBytes(n)
            assertArrayEquals(b, Crypto.b64(Crypto.b64(b)))
            assertArrayEquals(b, Crypto.hex(Crypto.hex(b)))
        }
        assertEquals("Zm9vYmE=", Crypto.b64("fooba".toByteArray()))
        assertArrayEquals(byteArrayOf(-5, -1), Crypto.b64("-_8"))
    }

    /** RFC 7914 : PBKDF2-HMAC-SHA256 (§11) et scrypt (§12). */
    @Test fun kdfVectors() {
        assertEquals(
            "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783",
            Crypto.hex(Crypto.pbkdf2Sha256("passwd".toByteArray(), "salt".toByteArray(), 1, 64)),
        )
        assertEquals(
            "77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906",
            Crypto.hex(Crypto.scrypt(ByteArray(0), ByteArray(0), 16, 1, 1, 64)),
        )
        assertEquals(
            "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b3731622eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
            Crypto.hex(Crypto.scrypt("password".toByteArray(), "NaCl".toByteArray(), 1024, 8, 16, 64)),
        )
    }

    private val sample = listOf(
        Account("1", "Proton", "alice", Crypto.randomBytes(20), created = 5),
        Account("2", "Steam", "bob", Crypto.randomBytes(10), Kind.STEAM, digits = 5),
    )

    @Test fun ownBackup() {
        val file = Backup.export(sample, "correct horse", n = 1024)
        assertTrue(Backup.read(file, null) is Backup.Result.Locked)
        val ok = Backup.read(file, "correct horse") as Backup.Result.Ok
        assertEquals(sample, ok.accounts)
        try { Backup.read(file, "mauvais"); fail() } catch (_: Crypto.BadPassword) {}
        assertEquals(sample, Backup.fromJson(Backup.toJson(sample)))
    }

    /** Coffre Aegis chiffré, fabriqué ici selon la documentation d'Aegis (docs/vault.md). */
    @Test fun aegis() {
        val entries = JSONObject().put("version", 2).put("entries", JSONArray()
            .put(JSONObject().put("type", "totp").put("name", "alice").put("issuer", "Proton")
                .put("info", JSONObject().put("secret", "JBSWY3DPEHPK3PXP").put("algo", "SHA256").put("digits", 6).put("period", 30)))
            .put(JSONObject().put("type", "hotp").put("name", "x").put("issuer", "y").put("info", JSONObject().put("secret", "JBSWY3DPEHPK3PXP")))
            .put(JSONObject().put("type", "steam").put("name", "bob").put("issuer", "Steam")
                .put("info", JSONObject().put("secret", "JBSWY3DPEHPK3PXP").put("algo", "SHA1").put("digits", 5).put("period", 30))))

        val plain = JSONObject().put("version", 1).put("header", JSONObject().put("slots", JSONObject.NULL).put("params", JSONObject.NULL)).put("db", entries)
        val r = Backup.read(plain.toString(), null) as Backup.Result.Ok
        assertEquals(listOf("Proton", "Steam"), r.accounts.map { it.issuer })
        assertEquals(Algo.SHA256, r.accounts[0].algo); assertEquals(Kind.STEAM, r.accounts[1].kind)

        val master = Crypto.randomBytes(32)
        val salt = Crypto.randomBytes(32)
        val slotKey = Crypto.scrypt("pass".toByteArray(), salt, 1024, 8, 1, 32)
        val kn = Crypto.randomBytes(12)
        val wrapped = Crypto.seal(slotKey, kn, master)
        val dn = Crypto.randomBytes(12)
        val db = Crypto.seal(master, dn, entries.toString().toByteArray())
        val enc = JSONObject().put("version", 1).put("header", JSONObject()
            .put("slots", JSONArray().put(JSONObject().put("type", 1).put("key", Crypto.hex(wrapped.copyOf(32)))
                .put("key_params", JSONObject().put("nonce", Crypto.hex(kn)).put("tag", Crypto.hex(wrapped.copyOfRange(32, 48))))
                .put("n", 1024).put("r", 8).put("p", 1).put("salt", Crypto.hex(salt))))
            .put("params", JSONObject().put("nonce", Crypto.hex(dn)).put("tag", Crypto.hex(db.copyOfRange(db.size - 16, db.size)))))
            .put("db", Crypto.b64(db.copyOf(db.size - 16)))
        assertTrue(Backup.read(enc.toString(), null) is Backup.Result.Locked)
        assertEquals(2, (Backup.read(enc.toString(), "pass") as Backup.Result.Ok).accounts.size)
        try { Backup.read(enc.toString(), "faux"); fail() } catch (_: Crypto.BadPassword) {}
    }

    @Test fun twoFas() {
        val services = JSONArray().put(JSONObject().put("name", "GitHub").put("secret", "JBSWY3DPEHPK3PXP")
            .put("otp", JSONObject().put("account", "carol").put("issuer", "GitHub").put("digits", 6).put("period", 30).put("algorithm", "SHA1").put("tokenType", "TOTP")))
        val plain = JSONObject().put("schemaVersion", 4).put("services", services)
        val r = Backup.read(plain.toString(), null) as Backup.Result.Ok
        assertEquals("GitHub", r.accounts.single().issuer); assertEquals("carol", r.accounts.single().name)

        val salt = Crypto.randomBytes(16); val iv = Crypto.randomBytes(12)
        val key = Crypto.pbkdf2Sha256("pw".toByteArray(), salt, 10_000, 32)
        val data = Crypto.seal(key, iv, services.toString().toByteArray())
        val enc = JSONObject().put("schemaVersion", 4).put("services", JSONArray())
            .put("servicesEncrypted", Crypto.b64(data) + ":" + Crypto.b64(salt) + ":" + Crypto.b64(iv))
        assertTrue(Backup.read(enc.toString(), null) is Backup.Result.Locked)
        assertEquals(1, (Backup.read(enc.toString(), "pw") as Backup.Result.Ok).accounts.size)
    }

    @Test fun linesAndMerge() {
        val r = Backup.read("otpauth://totp/A:a?secret=JBSWY3DPEHPK3PXP\n\notpauth://totp/B:b?secret=MZXW6YTBOI\nrien", null) as Backup.Result.Ok
        assertEquals(listOf("A", "B"), r.accounts.map { it.issuer })
        val (merged, added) = Backup.merge(r.accounts.take(1), r.accounts)
        assertEquals(2, merged.size); assertEquals(1, added)
        try { Backup.read("bonjour", null); fail() } catch (_: Backup.Unknown) {}
    }
}
