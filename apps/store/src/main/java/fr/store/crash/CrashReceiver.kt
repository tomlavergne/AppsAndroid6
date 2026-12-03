package fr.store.crash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.suite.core.crash.Crash
import org.json.JSONObject

/**
 * Rapport envoyé par une app de la suite au démarrage qui suit un plantage. Protégé par la
 * permission signature fr.suite.permission.CRASH (manifeste) : seules les apps de la suite y ont accès.
 */
class CrashReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Crash.ACTION) return
        val report = runCatching { JSONObject(intent.getStringExtra(Crash.EXTRA_REPORT) ?: return) }.getOrNull() ?: return
        // Seuls les champs connus sont gardés : rien d'autre ne peut partir du téléphone.
        val clean = JSONObject()
        listOf("package", "versionName", "versionCode", "sdk", "device", "thread", "date", "exception", "trace")
            .forEach { k -> report.opt(k)?.let { clean.put(k, it) } }
        Crashes.save(ctx, clean)
        Crashes.scheduleUpload(ctx)
    }
}
