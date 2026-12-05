package fr.fichiers.fs

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import fr.fichiers.data.Names
import fr.fichiers.data.Retention
import java.io.File

/** Élément de la corbeille : rangé dans [stored], à remettre à [original]. */
data class TrashItem(val id: Long, val name: String, val original: String, val stored: String, val trashedAt: Long, val size: Long, val dir: Boolean)

/**
 * Corbeille : chaque stockage a son dossier caché « .Corbeille » (un simple renommage, instantané même
 * pour un gros dossier), avec un « .nomedia » pour que Galerie et Musique l'ignorent. L'index est en base.
 */
class Trash(private val ctx: Context) : SQLiteOpenHelper(ctx, "fichiers.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE trash (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, original TEXT NOT NULL, " +
                "stored TEXT NOT NULL, trashed_at INTEGER NOT NULL, size INTEGER NOT NULL, dir INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized fun list(): List<TrashItem> =
        readableDatabase.query("trash", null, null, null, null, null, "trashed_at DESC").use { c ->
            val out = ArrayList<TrashItem>()
            while (c.moveToNext()) {
                out += TrashItem(
                    c.getLong(c.getColumnIndexOrThrow("id")), c.getString(c.getColumnIndexOrThrow("name")),
                    c.getString(c.getColumnIndexOrThrow("original")), c.getString(c.getColumnIndexOrThrow("stored")),
                    c.getLong(c.getColumnIndexOrThrow("trashed_at")), c.getLong(c.getColumnIndexOrThrow("size")),
                    c.getInt(c.getColumnIndexOrThrow("dir")) == 1,
                )
            }
            // Rangé à la main ailleurs, ou carte SD retirée et effacée : la ligne n'a plus d'objet.
            out.filter { File(it.stored).exists() || volumeMissing(it.stored) }
        }

    private fun volumeMissing(path: String) = Fs.volumeOf(ctx, path) == null

    fun totalSize() = list().sumOf { it.size }

    private fun dirFor(path: String): File? {
        val vol = Fs.volumeOf(ctx, path) ?: return null
        val d = File(vol.path, ".Corbeille")
        if (!d.isDirectory && !d.mkdirs()) return null
        File(d, ".nomedia").takeIf { !it.exists() }?.let { runCatching { it.createNewFile() } }
        return d
    }

    /** Résultat d'une mise à la corbeille : ce qui n'a pas pu y aller (stockage en lecture seule…), et les lignes créées. */
    data class Put(val failed: List<File>, val ids: List<Long>)

    fun put(files: List<File>): Put {
        val failed = ArrayList<File>()
        val ids = ArrayList<Long>()
        val scanned = ArrayList<String>()
        for (f in files) {
            val d = dirFor(f.path)
            if (d == null) { failed += f; continue }
            val stored = File(d, "${System.currentTimeMillis()}-${f.name}")
            val (size, _) = Fs.measure(listOf(f))
            val before = if (f.isDirectory) f.walkTopDown().take(2000).filter { it.isFile }.map { it.path }.toList() else listOf(f.path)
            val dir = f.isDirectory
            if (!f.renameTo(stored)) { failed += f; continue }
            synchronized(this) {
                ids += writableDatabase.insert("trash", null, ContentValues().apply {
                    put("name", f.name); put("original", f.path); put("stored", stored.path)
                    put("trashed_at", System.currentTimeMillis()); put("size", size); put("dir", if (dir) 1 else 0)
                })
            }
            scanned += before
        }
        Fs.scan(ctx, scanned)
        return Put(failed, ids)
    }

    /** « Annuler » juste après une mise à la corbeille. */
    fun restore(ids: List<Long>) = list().filter { it.id in ids }.forEach { restore(it) }

    /** Remet à sa place (sous un autre nom si la place est prise) ; renvoie le chemin obtenu, ou null. */
    fun restore(t: TrashItem): String? {
        val src = File(t.stored)
        val parent = File(Names.parent(t.original))
        if (!parent.isDirectory && !parent.mkdirs()) return null
        val target = File(parent, Names.unique(t.name, t.dir) { File(parent, it).exists() })
        if (!src.renameTo(target)) return null
        forget(t.id)
        Fs.scan(ctx, listOf(target.path))
        return target.path
    }

    fun delete(t: TrashItem) {
        File(t.stored).deleteRecursively()
        forget(t.id)
    }

    fun empty() = list().forEach(::delete)

    fun purge(now: Long) = list().filter { Retention.expired(it.trashedAt, now) }.forEach(::delete)

    @Synchronized private fun forget(id: Long) {
        writableDatabase.delete("trash", "id = ?", arrayOf("$id"))
    }
}
