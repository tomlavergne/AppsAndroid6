package fr.suite.core.crash

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import java.io.File

/**
 * Plantages des apps de la suite : le rapport est écrit dans l'app au moment du plantage, puis
 * remis au Store au démarrage suivant. Le Store l'envoie seulement si l'utilisateur l'a accepté.
 */
object Crash {
    const val ACTION = "fr.suite.action.CRASH"
    const val EXTRA_REPORT = "report"
    const val PERMISSION = "fr.suite.permission.CRASH"
    const val STORE = "fr.store"
    const val RECEIVER = "fr.store.crash.CrashReceiver"
    private const val KEEP = 20

    @Volatile private var installed = false

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
        Thread { runCatching { deliver(app) } }.apply { isDaemon = true }.start()
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "crash").apply { mkdirs() }

    private fun write(ctx: Context, thread: Thread, error: Throwable) {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val now = System.currentTimeMillis()
        val json = Report.build(
            ctx.packageName, info.versionName.orEmpty(), code, Build.VERSION.SDK_INT,
            "${Build.MANUFACTURER} ${Build.MODEL}", thread.name, now, error,
        )
        File(dir(ctx), "$now.json").writeText(json.toString())
        dir(ctx).listFiles()?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
    }

    private fun storeInstalled(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(STORE, 0); true }.getOrDefault(false)

    /** Remet les rapports en attente au Store ; sans Store, ils restent ici (20 au plus). */
    fun deliver(ctx: Context) {
        val files = dir(ctx).listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
        if (files.isEmpty() || !storeInstalled(ctx)) return
        files.forEach { f ->
            val i = Intent(ACTION).setComponent(ComponentName(STORE, RECEIVER)).putExtra(EXTRA_REPORT, f.readText())
            ctx.sendBroadcast(i, PERMISSION)
            f.delete()
        }
    }
}

/** Lancé par Android au démarrage de chaque app de la suite, avant son Application.onCreate. */
class CrashInit : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { Crash.install(it) }
        return true
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
