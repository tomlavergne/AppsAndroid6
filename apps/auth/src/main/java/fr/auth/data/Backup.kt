package fr.auth.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Sauvegardes et imports. Kotlin pur (org.json), testé.
 * - Liste des comptes en JSON (contenu du coffre et des sauvegardes).
 * - Sauvegarde d'Authentificateur : chiffrée par mot de passe (scrypt + AES-GCM).
 * - Imports : Aegis (clair ou chiffré), 2FAS (clair ou chiffré), texte de liens otpauth.
 */
object Backup {
    const val FORMAT = "fr.auth.backup"

    /** Paramètres scrypt des sauvegardes (ceux d'Aegis : ~1 s et 32 Mo sur un vieux téléphone). */
    const val SCRYPT_N = 32768

    // ------------------------------------------------------------------ liste des comptes

    fun toJson(accounts: List<Account>): String = JSONObject()
        .put("version", 1)
        .put("accounts", JSONArray().apply {
            accounts.forEach { a ->
                put(JSONObject()
                    .put("id", a.id).put("issuer", a.issuer).put("name", a.name)
                    .put("secret", Otp.base32(a.secret)).put("kind", a.kind.name).put("algo", a.algo.name)
                    .put("digits", a.digits).put("period", a.period).put("created", a.created))
            }
        }).toString()

    fun fromJson(json: String): List<Account> {
        val arr = JSONObject(json).optJSONArray("accounts") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val secret = Otp.base32(o.optString("secret")) ?: return@mapNotNull null
            Account(
                id = o.optString("id").ifEmpty { OtpUri.newId() },
                issuer = o.optString("issuer"), name = o.optString("name"), secret = secret,
                kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrDefault(Kind.TOTP),
                algo = Algo.of(o.optString("algo")),
                digits = o.optInt("digits", 6), period = o.optInt("period", 30), created = o.optLong("created"),
            )
        }
    }

    // ------------------------------------------------------------------ sauvegarde chiffrée

    fun export(accounts: List<Account>, password: String, n: Int = SCRYPT_N): String {
        val salt = Crypto.randomBytes(32)
        val nonce = Crypto.randomBytes(12)
        val key = Crypto.scrypt(password.toByteArray(Charsets.UTF_8), salt, n, 8, 1, 32)
        val sealed = Crypto.seal(key, nonce, toJson(accounts).toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", FORMAT).put("version", 1)
            .put("kdf", JSONObject().put("type", "scrypt").put("n", n).put("r", 8).put("p", 1).put("salt", Crypto.hex(salt)))
            .put("nonce", Crypto.hex(nonce))
            .put("data", Crypto.b64(sealed))
            .toString(2)
    }

    // ------------------------------------------------------------------ lecture d'un fichier

    sealed interface Result {
        /** Comptes lus, et d'où ils viennent (« Aegis »…). */
        data class Ok(val accounts: List<Account>, val source: String) : Result
        /** Fichier chiffré : il faut le mot de passe. */
        data class Locked(val source: String) : Result
    }

    class Unknown : Exception("Ce fichier n'est pas une sauvegarde reconnue (Authentificateur, Aegis, 2FAS ou liens otpauth).")

    /** Lit un fichier de sauvegarde ou d'export ; [password] pour les fichiers chiffrés. */
    fun read(text: String, password: String?, now: Long = 0): Result {
        val t = text.trim()
        val o = if (t.startsWith("{")) runCatching { JSONObject(t) }.getOrNull() else null
        return when {
            o != null && o.optString("format") == FORMAT -> readOwn(o, password)
            o != null && o.has("header") && o.has("db") -> readAegis(o, password, now)
            o != null && o.has("services") -> readTwoFas(o, password, now)
            t.contains("otpauth") -> readLines(t, now)
            else -> throw Unknown()
        }
    }

    private fun readOwn(o: JSONObject, password: String?): Result {
        password ?: return Result.Locked("Authentificateur")
        val kdf = o.getJSONObject("kdf")
        val key = Crypto.scrypt(
            password.toByteArray(Charsets.UTF_8), Crypto.hex(kdf.getString("salt")) ?: throw Unknown(),
            kdf.getInt("n"), kdf.getInt("r"), kdf.getInt("p"), 32,
        )
        val plain = Crypto.open(key, Crypto.hex(o.getString("nonce")) ?: throw Unknown(), Crypto.b64(o.getString("data")) ?: throw Unknown())
        return Result.Ok(fromJson(plain.toString(Charsets.UTF_8)), "Authentificateur")
    }

    // Aegis : https://github.com/beemdevelopment/Aegis/blob/master/docs/vault.md
    private fun readAegis(o: JSONObject, password: String?, now: Long): Result {
        val header = o.getJSONObject("header")
        val db: JSONObject = if (header.isNull("slots")) {
            o.getJSONObject("db")
        } else {
            password ?: return Result.Locked("Aegis")
            val slots = header.getJSONArray("slots")
            var master: ByteArray? = null
            for (i in 0 until slots.length()) {
                val s = slots.getJSONObject(i)
                if (s.optInt("type") != 1) continue // 1 : mot de passe ; 2 : empreinte (inutilisable ici)
                val key = Crypto.scrypt(password.toByteArray(Charsets.UTF_8), Crypto.hex(s.getString("salt")) ?: continue, s.getInt("n"), s.getInt("r"), s.getInt("p"), 32)
                val kp = s.getJSONObject("key_params")
                master = runCatching {
                    Crypto.open(key, Crypto.hex(kp.getString("nonce"))!!, Crypto.hex(s.getString("key"))!! + Crypto.hex(kp.getString("tag"))!!)
                }.getOrNull() ?: continue
                break
            }
            val mk = master ?: throw Crypto.BadPassword()
            val params = header.getJSONObject("params")
            val sealed = (Crypto.b64(o.getString("db")) ?: throw Unknown()) + (Crypto.hex(params.getString("tag")) ?: throw Unknown())
            JSONObject(Crypto.open(mk, Crypto.hex(params.getString("nonce")) ?: throw Unknown(), sealed).toString(Charsets.UTF_8))
        }
        val entries = db.optJSONArray("entries") ?: JSONArray()
        val out = (0 until entries.length()).mapNotNull { i ->
            val e = entries.getJSONObject(i)
            val type = e.optString("type")
            if (type != "totp" && type != "steam") return@mapNotNull null
            val info = e.getJSONObject("info")
            val secret = Otp.base32(info.optString("secret")) ?: return@mapNotNull null
            Account(
                OtpUri.newId(), e.optString("issuer"), e.optString("name"), secret,
                if (type == "steam") Kind.STEAM else Kind.TOTP, Algo.of(info.optString("algo")),
                info.optInt("digits", 6), info.optInt("period", 30), now,
            )
        }
        return Result.Ok(out, "Aegis")
    }

    // 2FAS : services en clair, ou « servicesEncrypted » = données:sel:iv (Base64), PBKDF2-SHA256 10 000 tours, AES-GCM.
    private fun readTwoFas(o: JSONObject, password: String?, now: Long): Result {
        val enc = o.optString("servicesEncrypted")
        val services: JSONArray = if (enc.isNotEmpty()) {
            password ?: return Result.Locked("2FAS")
            val parts = enc.split(':')
            if (parts.size < 3) throw Unknown()
            val data = Crypto.b64(parts[0]) ?: throw Unknown()
            val salt = Crypto.b64(parts[1]) ?: throw Unknown()
            val iv = Crypto.b64(parts[2]) ?: throw Unknown()
            val key = Crypto.pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, 10_000, 32)
            JSONArray(Crypto.open(key, iv, data).toString(Charsets.UTF_8))
        } else {
            o.getJSONArray("services")
        }
        val out = (0 until services.length()).mapNotNull { i ->
            val s = services.getJSONObject(i)
            val otp = s.optJSONObject("otp") ?: JSONObject()
            val type = otp.optString("tokenType", "TOTP").uppercase()
            if (type != "TOTP" && type != "STEAM") return@mapNotNull null
            val secret = Otp.base32(s.optString("secret")) ?: return@mapNotNull null
            Account(
                OtpUri.newId(), otp.optString("issuer").ifEmpty { s.optString("name") }, otp.optString("account"), secret,
                if (type == "STEAM") Kind.STEAM else Kind.TOTP, Algo.of(otp.optString("algorithm")),
                otp.optInt("digits", 6), otp.optInt("period", 30), now,
            )
        }
        return Result.Ok(out, "2FAS")
    }

    /** Un lien otpauth par ligne (export texte de nombreuses apps). */
    private fun readLines(t: String, now: Long): Result {
        val out = t.lineSequence().map { it.trim() }.filter { it.startsWith("otpauth", ignoreCase = true) }
            .flatMap { line -> runCatching { OtpUri.parse(line, now) }.getOrDefault(emptyList()) }.toList()
        if (out.isEmpty()) throw Unknown()
        return Result.Ok(out, "liens otpauth")
    }

    /** Ajoute [incoming] à [current] sans doublon ; renvoie la nouvelle liste et le nombre d'ajouts. */
    fun merge(current: List<Account>, incoming: List<Account>): Pair<List<Account>, Int> {
        val out = current.toMutableList()
        var added = 0
        for (a in incoming) if (out.none { it.sameAs(a) }) { out += a; added++ }
        return out to added
    }
}
