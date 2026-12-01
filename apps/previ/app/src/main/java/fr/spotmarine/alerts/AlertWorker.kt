package fr.spotmarine.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.spotmarine.data.Api
import fr.spotmarine.data.Prefs
import fr.spotmarine.data.WeatherRepository
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Tides
import java.util.concurrent.TimeUnit

/** Vérification légère, toutes les 3 h, réseau requis, batterie non faible, sans GPS. */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        val repo = WeatherRepository(applicationContext)
        val rules = prefs.rules.filter { it.enabled }
        if (rules.isEmpty()) return Result.success()
        val spots = prefs.favorites.associateBy { it.id }
        val now = Fmt.nowSec()
        var failures = 0
        for ((spotId, spotRules) in rules.groupBy { it.spotId }) {
            val spot = spots[spotId] ?: continue
            try {
                val fc = repo.forecast(spot, Api.BEST, maxAgeMs = 2 * WeatherRepository.HOUR).data
                val mar = runCatching { repo.marine(spot, maxAgeMs = 6 * WeatherRepository.HOUR).data }.getOrNull()
                for (r in spotRules) {
                    val tide = Tides.forSpot(spot, mar, now - 86400, now + 3 * 86400)
                    val w = AlertEvaluator.firstWindow(r, fc, mar, tide, now)
                    prefs.setRuleStatus(r.id, w?.start ?: 0)
                    if (w != null && prefs.notifiedWindow(r.id) != w.start) {
                        Notifier.window(applicationContext, r.id.hashCode(), spot.name, w.describe(now))
                        prefs.setNotifiedWindow(r.id, w.start)
                    }
                }
            } catch (e: Exception) {
                failures++
            }
        }
        return if (failures > 0 && runAttemptCount < 2) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC = "alert_check"

        private val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<AlertWorker>(3, TimeUnit.HOURS, 30, TimeUnit.MINUTES)
                .setConstraints(constraints).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun runNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<AlertWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueue(req)
        }
    }
}
