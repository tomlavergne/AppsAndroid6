package fr.auth.vault

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.AtomicFile
import fr.auth.data.Account
import fr.auth.data.Backup
import fr.auth.data.Crypto
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Coffre des comptes, chiffré sur le téléphone.
 * - Une clé du Keystore d'Android (jamais lisible, liée au verrouillage du téléphone : utilisable
 *   [AUTH_SECONDS] s après un déverrouillage) chiffre une clé de données aléatoire (`key.bin`).
 * - La clé de données chiffre la liste des comptes (`vault.bin`, AES-GCM). Elle ne reste en mémoire
 *   que tant que l'app est ouverte ([lock] l'efface).
 * Si le verrouillage du téléphone est retiré, Android détruit la clé du Keystore : le coffre devient
 * illisible ([State.INVALIDATED]) ; seule une sauvegarde permet alors de retrouver les comptes.
 */
object Vault {
    enum class State {
        /** Pas de verrouillage d'écran sécurisé : rien n'est possible. */
        NO_LOCK,
        /** Il faut confirmer le verrouillage du téléphone (code, schéma, empreinte). */
        NEEDS_AUTH,
        /** Clé détruite par Android (verrouillage retiré ou réinitialisé). */
        INVALIDATED,
        UNLOCKED,
    }

    private const val ALIAS = "fr.auth.vault"
    private const val AUTH_SECONDS = 30

    private var dataKey: ByteArray? = null
    var accounts: List<Account> = emptyList()
        private set

    val unlocked get() = dataKey != null

    private fun dir(ctx: Context) = ctx.applicationContext.filesDir
    private fun keyFile(ctx: Context) = File(dir(ctx), "key.bin")
    private fun vaultFile(ctx: Context) = AtomicFile(File(dir(ctx), "vault.bin"))

    fun deviceSecure(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * Ouvre le coffre (ou le crée au premier lancement) si le téléphone vient d'être déverrouillé ;
     * sinon dit ce qu'il manque. À appeler sur le fil principal : rapide (pas de dérivation de mot de passe).
     */
    fun open(ctx: Context): State {
        if (unlocked) return State.UNLOCKED
        if (!deviceSecure(ctx)) return State.NO_LOCK
        return try {
            val kf = keyFile(ctx)
            if (!kf.exists()) create(ctx) else unwrap(ctx, kf.readBytes())
            State.UNLOCKED
        } catch (e: UserNotAuthenticatedException) {
            State.NEEDS_AUTH
        } catch (e: KeyPermanentlyInvalidatedException) {
            State.INVALIDATED
        } catch (e: Missing) {
            State.INVALIDATED
        } catch (e: Crypto.BadPassword) {
            State.INVALIDATED
        } catch (e: java.security.GeneralSecurityException) {
            android.util.Log.w("Vault", "Coffre illisible : ${e.javaClass.name}")
            State.INVALIDATED
        }
    }

    private class Missing : Exception()

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun storeKey(): SecretKey? = keyStore().getKey(ALIAS, null) as? SecretKey

    private fun newStoreKey(): SecretKey {
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
                .build(),
        )
        return g.generateKey()
    }

    /** Premier lancement : clé du Keystore, clé de données, coffre vide. */
    private fun create(ctx: Context) {
        val sk = storeKey() ?: newStoreKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, sk) // UserNotAuthenticatedException si pas déverrouillé récemment
        val dk = Crypto.randomBytes(32)
        val wrapped = cipher.doFinal(dk)
        keyFile(ctx).writeBytes(cipher.iv + wrapped)
        dataKey = dk
        accounts = emptyList()
        save(ctx)
    }

    private fun unwrap(ctx: Context, blob: ByteArray) {
        val sk = storeKey() ?: throw Missing()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, blob, 0, 12))
        val dk = cipher.doFinal(blob, 12, blob.size - 12)
        val f = vaultFile(ctx)
        val list = if (f.baseFile.exists()) {
            val data = f.readFully()
            Backup.fromJson(Crypto.open(dk, data.copyOf(12), data.copyOfRange(12, data.size)).toString(Charsets.UTF_8))
        } else emptyList()
        dataKey = dk
        accounts = list
    }

    fun lock() {
        dataKey?.fill(0)
        dataKey = null
        accounts = emptyList()
    }

    /** Remplace la liste et l'enregistre (chiffrée). */
    fun replace(ctx: Context, list: List<Account>) {
        accounts = list
        save(ctx)
    }

    private fun save(ctx: Context) {
        val dk = dataKey ?: error("Coffre fermé")
        val nonce = Crypto.randomBytes(12)
        val sealed = Crypto.seal(dk, nonce, Backup.toJson(accounts).toByteArray(Charsets.UTF_8))
        val f = vaultFile(ctx)
        val out = f.startWrite()
        try {
            out.write(nonce + sealed)
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }

    /** Efface tout (coffre illisible) : on repart d'un coffre vide. */
    fun reset(ctx: Context) {
        lock()
        keyFile(ctx).delete()
        vaultFile(ctx).delete()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }
}
