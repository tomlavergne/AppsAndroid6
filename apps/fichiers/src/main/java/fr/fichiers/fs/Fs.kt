package fr.fichiers.fs

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import fr.fichiers.data.Entry
import java.io.File

/** Un espace de stockage : mémoire interne, carte SD, clé USB. */
data class Volume(val path: String, val name: String, val kind: Kind) {
    enum class Kind { INTERNAL, SD, USB }

    val total get() = runCatching { StatFs(path).totalBytes }.getOrDefault(0L)
    val free get() = runCatching { StatFs(path).availableBytes }.getOrDefault(0L)
}

/** Accès aux fichiers : autorisation, stockages, contenu d'un dossier. */
object Fs {
    /** Tous les fichiers lisibles et modifiables : « Accès à tous les fichiers » (Android 11+) ou stockage (avant). */
    fun granted(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    val internal: String get() = Environment.getExternalStorageDirectory().path

    fun volumes(ctx: Context): List<Volume> {
        val out = ArrayList<Volume>()
        out += Volume(internal, "Mémoire interne", Volume.Kind.INTERNAL)
        val seen = hashSetOf(internal)
        val sm = ctx.getSystemService(StorageManager::class.java)
        if (Build.VERSION.SDK_INT >= 24 && sm != null) {
            for (v in sm.storageVolumes) {
                if (v.isPrimary || v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                val path = volumePath(v) ?: continue
                if (!seen.add(path)) continue
                val desc = v.getDescription(ctx).orEmpty()
                val usb = desc.contains("USB", ignoreCase = true)
                out += Volume(path, desc.ifBlank { if (usb) "Clé USB" else "Carte SD" }, if (usb) Volume.Kind.USB else Volume.Kind.SD)
            }
        }
        // Android 6 (et repli) : les dossiers privés de l'app sur chaque stockage donnent leurs racines.
        for (d in ctx.getExternalFilesDirs(null).drop(1)) {
            val path = d?.path?.substringBefore("/Android/data/") ?: continue
            if (!seen.add(path) || !File(path).exists()) continue
            out += Volume(path, "Carte SD", Volume.Kind.SD)
        }
        return out
    }

    private fun volumePath(v: android.os.storage.StorageVolume): String? =
        if (Build.VERSION.SDK_INT >= 30) v.directory?.path
        else runCatching { v.javaClass.getMethod("getPath").invoke(v) as? String }.getOrNull()

    /** Le stockage qui contient [path]. */
    fun volumeOf(ctx: Context, path: String): Volume? =
        volumes(ctx).filter { fr.fichiers.data.Names.inside(path, it.path) }.maxByOrNull { it.path.length }

    fun entry(f: File, withCount: Boolean = true): Entry {
        val dir = f.isDirectory
        return Entry(
            f.path, f.name, dir, if (dir) 0 else f.length(), f.lastModified(),
            if (dir && withCount) f.list()?.count { !it.startsWith(".") } ?: -1 else -1,
        )
    }

    /** Contenu d'un dossier, sans les fichiers cachés ; null si illisible. */
    fun list(dir: String): List<Entry>? {
        val files = File(dir).listFiles() ?: return null
        return files.filter { !it.name.startsWith(".") }.map { entry(it) }
    }

    /** Taille et nombre de fichiers (dossiers parcourus) ; [cancel] arrête le calcul. */
    fun measure(files: List<File>, cancel: () -> Boolean = { false }): Pair<Long, Int> {
        var size = 0L
        var count = 0
        val stack = ArrayDeque(files)
        while (stack.isNotEmpty() && !cancel()) {
            val f = stack.removeLast()
            if (f.isDirectory) f.listFiles()?.let { stack.addAll(it) }
            else { size += f.length(); count++ }
        }
        return size to count
    }

    /** Prévient le MediaStore (Galerie, Musique…) : fichiers ajoutés, déplacés ou supprimés. */
    fun scan(ctx: Context, paths: Collection<String>) {
        if (paths.isEmpty()) return
        val all = ArrayList<String>()
        for (p in paths) {
            val f = File(p)
            if (f.isDirectory) {
                f.walkTopDown().take(2000).filter { it.isFile }.forEach { all += it.path }
            } else all += p
            if (all.size > 4000) break
        }
        runCatching { MediaScannerConnection.scanFile(ctx.applicationContext, all.toTypedArray(), null, null) }
    }
}
