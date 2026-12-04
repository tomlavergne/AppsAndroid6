package fr.store.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.File

/** Catalogue (téléchargé, ou dernière copie hors ligne) et apps installées. */
object Repo {
    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "index.json")

    fun cached(ctx: Context): Catalog? =
        runCatching { Catalog.parse(cacheFile(ctx).readText()) }.getOrNull()

    /** Télécharge le catalogue et le garde pour le mode hors ligne. */
    fun fetch(ctx: Context, url: String): Catalog {
        val text = Net.text(url)
        val catalog = Catalog.parse(text)
        val tmp = File(ctx.filesDir, "index.json.tmp")
        tmp.writeText(text)
        tmp.renameTo(cacheFile(ctx))
        return catalog
    }

    /** versionCode et versionName installés, ou null. */
    fun installed(ctx: Context, pkg: String): Pair<Long, String>? = runCatching {
        val info = ctx.packageManager.getPackageInfo(pkg, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        code to info.versionName.orEmpty()
    }.getOrNull()

    fun entries(ctx: Context, catalog: Catalog, channel: String): List<Entry> =
        catalog.apps.map { a ->
            val i = installed(ctx, a.pkg)
            Resolver.entry(a, channel, Build.VERSION.SDK_INT, i?.first, i?.second, Build.SUPPORTED_ABIS.toList())
        }.sortedWith(compareBy({ it.state != State.UPDATE }, { it.app.name.lowercase() }))

    fun launchable(ctx: Context, pkg: String) = ctx.packageManager.getLaunchIntentForPackage(pkg) != null

    /**
     * Icône de l'app : celle du système si l'app est installée (une copie est gardée sur le disque),
     * sinon la dernière copie, pour qu'une app désinstallée garde son icône dans le Store.
     */
    fun icon(ctx: Context, pkg: String): Drawable? {
        val file = iconFile(ctx, pkg)
        val live = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()
        if (live != null) {
            val updated = runCatching { ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0L)
            if (!file.isFile || file.lastModified() < updated) save(live, file)
            return live
        }
        return runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.let { BitmapDrawable(ctx.resources, it) }
    }

    /** Garde les icônes des apps du catalogue installées (appelé hors du fil principal). */
    fun keepIcons(ctx: Context, catalog: Catalog) {
        catalog.apps.forEach { if (isInstalled(ctx, it.pkg)) icon(ctx, it.pkg) }
    }

    private fun iconFile(ctx: Context, pkg: String) = File(File(ctx.filesDir, "icons"), "$pkg.png")

    private fun save(d: Drawable, file: File) {
        runCatching {
            val size = ICON_PX
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val bounds = d.copyBounds()
            d.setBounds(0, 0, size, size)
            d.draw(Canvas(bmp))
            d.bounds = bounds
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file)
            bmp.recycle()
        }
    }

    private const val ICON_PX = 192

    fun isInstalled(ctx: Context, pkg: String) = installed(ctx, pkg) != null
}
