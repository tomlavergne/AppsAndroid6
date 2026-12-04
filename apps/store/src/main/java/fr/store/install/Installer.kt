package fr.store.install

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import fr.store.App
import fr.store.Task
import fr.store.data.Entry
import fr.store.data.Hash
import fr.store.data.Net
import fr.store.data.Release
import fr.store.owner.Owner
import java.io.File

/**
 * Téléchargement, contrôles et installation par PackageInstaller.
 *
 * Installé en app privilégiée (/system/priv-app, image de l'intégrateur), le Store a
 * INSTALL_PACKAGES et installe sans rien demander ; de même quand il est propriétaire de l'appareil
 * (mode géré, posé par adb, voir Owner). Sinon Android affiche sa confirmation.
 */
object Installer {
    const val ACTION_STATUS = "fr.store.action.INSTALL_STATUS"
    const val EXTRA_PKG = "pkg"
    const val EXTRA_SILENT = "silent"

    /** Le Store peut installer et désinstaller sans confirmation. */
    fun privileged(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.INSTALL_PACKAGES) == PackageManager.PERMISSION_GRANTED || Owner.active(ctx)

    /** Installer est permis (sans compter la confirmation à chaque fois). */
    @Suppress("DEPRECATION")
    fun allowed(ctx: Context): Boolean = when {
        privileged(ctx) -> true
        Build.VERSION.SDK_INT >= 26 -> ctx.packageManager.canRequestPackageInstalls()
        else -> Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1
    }

    /** Écran des réglages où autoriser l'installation : propre à l'app (8+) ou « Sources inconnues » (6-7). */
    fun allowIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
        else Intent(Settings.ACTION_SECURITY_SETTINGS)

    // --- Signatures ---

    @SuppressLint("PackageManagerGetSignatures")
    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo?): Set<String>? {
        info ?: return null
        val sigs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return sigs?.takeIf { it.isNotEmpty() }?.map { Hash.sha256(it.toByteArray()) }?.toSet()
    }

    @Suppress("DEPRECATION")
    private val signatureFlag get() =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** Empreintes SHA-256 du certificat du Store, donc de la clé de la suite. */
    fun ownCerts(ctx: Context): Set<String> =
        certs(runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, signatureFlag) }.getOrNull()).orEmpty()

    // --- Installation ---

    private fun apkFile(ctx: Context, pkg: String, r: Release) = File(File(ctx.cacheDir, "apk"), "$pkg-${r.versionCode}.apk")

    /**
     * Télécharge, vérifie et soumet l'installation de la meilleure version de [entry]. Bloquant.
     * Le résultat arrive dans InstallReceiver. Lève une exception avec un message lisible en cas d'échec.
     */
    fun install(ctx: Context, entry: Entry, silent: Boolean = false) {
        val app = App.instance
        val r = entry.best ?: error("Aucune version disponible")
        val pkg = entry.pkg
        try {
            val file = apkFile(ctx, pkg, r)
            file.parentFile?.listFiles()?.filter { it.name.startsWith("$pkg-") && it != file }?.forEach { it.delete() }
            if (!(file.isFile && Hash.sha256(file) == r.sha256)) {
                app.setTask(pkg, Task.Downloading(0))
                Net.download(r.url, file, r.size) { app.setTask(pkg, Task.Downloading(it)) }
                if (Hash.sha256(file) != r.sha256) {
                    file.delete()
                    error("Fichier altéré ou incomplet (empreinte SHA-256 différente)")
                }
            }
            verify(ctx, file, pkg, r)
            app.setTask(pkg, Task.Installing)
            commit(ctx, file, pkg, silent)
        } catch (e: Exception) {
            app.setTask(pkg, Task.Failed(e.message ?: "Échec de l'installation"))
            throw e
        }
    }

    /** Le fichier doit être l'app attendue, dans la bonne version, signée avec la clé de la suite. */
    private fun verify(ctx: Context, file: File, pkg: String, r: Release) {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, signatureFlag)
            ?: error("Fichier d'installation illisible")
        if (info.packageName != pkg) error("Ce fichier n'est pas l'app attendue (${info.packageName})")
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (code != r.versionCode) error("Version inattendue dans le fichier ($code au lieu de ${r.versionCode})")
        val theirs = certs(info)
        val ours = ownCerts(ctx)
        // Android ancien : la signature d'un fichier non installé n'est pas toujours lisible. L'empreinte
        // SHA-256 du catalogue a déjà été vérifiée, et Android refusera toute mise à jour mal signée.
        if (theirs != null && ours.isNotEmpty() && theirs != ours) error("App non signée par la suite : installation refusée")
    }

    /** Préparation par adb (mode géré) : installe un APK local tel quel, sans passer par le catalogue. */
    fun installFile(ctx: Context, file: File) {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0) ?: error("Fichier d'installation illisible")
        commit(ctx, file, info.packageName, silent = true)
    }

    private fun commit(ctx: Context, file: File, pkg: String, silent: Boolean) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out, 64 * 1024) }
                    s.fsync(out)
                }
                s.commit(statusIntent(ctx, id, pkg, silent).intentSender)
            }
        } catch (e: Exception) {
            runCatching { pi.abandonSession(id) }
            throw e
        }
    }

    private fun statusIntent(ctx: Context, id: Int, pkg: String, silent: Boolean): PendingIntent {
        val i = Intent(ctx, InstallReceiver::class.java).setAction(ACTION_STATUS)
            .putExtra(EXTRA_PKG, pkg).putExtra(EXTRA_SILENT, silent)
        // Android complète l'intention avec le statut : elle doit rester modifiable.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, id, i, flags)
    }

    // --- Désinstallation ---

    /** Sans confirmation si privilégié ; sinon l'écran de désinstallation d'Android. */
    @SuppressLint("MissingPermission")
    fun uninstall(ctx: Context, pkg: String) {
        if (privileged(ctx)) {
            App.instance.setTask(pkg, Task.Installing)
            ctx.packageManager.packageInstaller.uninstall(pkg, statusIntent(ctx, pkg.hashCode(), pkg, false).intentSender)
        } else {
            @Suppress("DEPRECATION")
            ctx.startActivity(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Fichiers téléchargés qui ne servent plus. */
    fun cleanup(ctx: Context) {
        File(ctx.cacheDir, "apk").listFiles()?.forEach { it.delete() }
    }
}
