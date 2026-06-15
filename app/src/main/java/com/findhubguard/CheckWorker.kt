package com.findhubguard

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = Prefs(applicationContext)
            val dbPath = File(applicationContext.filesDir, "findhub_guard.db").absolutePath
            val phone = Loc.last(applicationContext)
            val cfg = prefs.buildCheckConfig(dbPath, phone?.first, phone?.second)
            val res = JSONObject(App.py().callAttr("run_check", cfg.toString()).toString())
            if (res.optBoolean("ok")) {
                val events = res.getJSONArray("events")
                for (i in 0 until events.length())
                    Notifications.notifyEvent(applicationContext, events.getJSONObject(i), prefs)
            }
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
    companion object {
        private const val PERIODIC = "fhg_periodic"; private const val ONCE = "fhg_once"
        fun schedule(ctx: Context, intervalSeconds: Long) {
            val minutes = (intervalSeconds / 60).coerceAtLeast(15)
            val req = PeriodicWorkRequestBuilder<CheckWorker>(minutes, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
        fun runOnce(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CheckWorker>().build())
        }
        fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC) }
    }
}
