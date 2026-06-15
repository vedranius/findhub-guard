package com.findhubguard

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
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
            val cfg = prefs.buildCheckConfig(dbPath)

            val resStr = App.py().callAttr("run_check", cfg.toString()).toString()
            val res = JSONObject(resStr)
            if (res.optBoolean("ok")) {
                val events = res.getJSONArray("events")
                for (i in 0 until events.length()) notify(events.getJSONObject(i))
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun notify(ev: JSONObject) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        val isBreach = ev.optString("type") == "breach"
        val title = if (isBreach) "⚠ ${ev.optString("name")} izašao iz zone"
                    else "✓ ${ev.optString("name")} vratio se u zonu"
        val text = if (isBreach)
            "${ev.optInt("distance")} m od centra • ${ev.optDouble("lat")}, ${ev.optDouble("lon")}"
        else
            "${ev.optDouble("lat")}, ${ev.optDouble("lon")}"

        val n = NotificationCompat.Builder(applicationContext, App.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${ev.optString("maps")}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            nm.notify(ev.optString("name").hashCode() + ev.optInt("time"), n)
        }
    }

    companion object {
        private const val PERIODIC = "fhg_periodic"
        private const val ONCE = "fhg_once"

        fun schedule(ctx: Context, intervalSeconds: Long) {
            // WorkManager minimum period is 15 minutes.
            val minutes = (intervalSeconds / 60).coerceAtLeast(15)
            val req = PeriodicWorkRequestBuilder<CheckWorker>(minutes, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req
            )
        }

        fun runOnce(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<CheckWorker>().build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                ONCE, androidx.work.ExistingWorkPolicy.REPLACE, req
            )
        }
    }
}
