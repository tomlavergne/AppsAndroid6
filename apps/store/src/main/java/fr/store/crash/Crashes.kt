package fr.store.crash

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.store.App
import fr.store.data.Net
import org.json.JSONObject
import java.io.File

/**
 * Rapports de plantage reçus des apps de la suite (voir core/crash). Gardés sur le téléphone ;
 * envoyés à l'adresse du catalogue (crashUrl) seulement si l'utilisateur l'a accepté.
 */
object Crashes {
    private const val KEEP = 50

    private fun dir(ctx: Context) = File(ctx.filesDir, "reports").apply { mkdirs() }

    fun list(ctx: Context): List<File> =
        dir(ctx).listFiles()?.filter { it.name.endsWith(".json") }?.sortedByDescending { it.name }.orEmpty()

    fun save(ctx: Context, report: JSONObject) {
        val pkg = report.optString("package", "inconnu").replace(Regex("[^a-zA-Z0-9._]"), "_")
        File(dir(ctx), "${System.currentTimeMillis()}-$pkg.json").writeText(report.toString())
        list(ctx).drop(KEEP).forEach { it.delete() }
    }

    fun clear(ctx: Context) = list(ctx).forEach { it.delete() }

    /** Texte lisible de tous les rapports, pour les partager à la main. */
    fun text(ctx: Context): String = list(ctx).joinToString("\n\n") { f ->
        runCatching {
            val j = JSONObject(f.readText())
            buildString {
                append("${j.optString("package")} ${j.optString("versionName")} (${j.optLong("versionCode")})\n")
                append("${j.optString("device")}, Android API ${j.optInt("sdk")}, ${java.util.Date(j.optLong("date"))}\n")
                val t = j.optJSONArray("trace")
                if (t != null) for (i in 0 until t.length()) append(t.optString(i)).append('\n')
            }
        }.getOrDefault(f.name)
    }

    /** Envoie les rapports en attente ; supprime ceux que le serveur a reçus. Bloquant. */
    fun upload(ctx: Context) {
        val app = App.instance
        if (!app.prefs.crashConsent) return
        val url = app.catalog?.crashUrl?.takeIf { it.startsWith("https://") } ?: return
        list(ctx).forEach { f -> if (Net.postJson(url, f.readText()) in 200..299) f.delete() }
    }

    fun scheduleUpload(ctx: Context) {
        if (!App.instance.prefs.crashConsent) return
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("crash-upload", ExistingWorkPolicy.KEEP, req)
    }

    class UploadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result = runCatching { upload(applicationContext) }
            .fold({ Result.success() }, { Result.retry() })
    }
}
