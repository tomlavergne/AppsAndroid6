package fr.store.data

import android.content.Context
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

    fun icon(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()

    fun isInstalled(ctx: Context, pkg: String) = installed(ctx, pkg) != null
}
