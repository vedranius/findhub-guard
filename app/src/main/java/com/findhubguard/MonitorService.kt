package com.findhubguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** Foreground service that runs geofence checks down to a 1-minute interval
 *  (WorkManager's floor is 15 min, so we use a foreground service instead). */
class MonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs(this).monitoring = false
            CheckWorker.cancel(this)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground()
        Prefs(this).monitoring = true
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        val prefs = Prefs(applicationContext)
        val pm = getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        while (scope.isActive) {
            val wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "fhg:check")
            try {
                wl.acquire(180_000)
                val db = File(applicationContext.filesDir, "findhub_guard.db").absolutePath
                val phone = Loc.last(applicationContext)
                if (prefs.pawLinked) {
                    try { Bridge.ensureFresh(applicationContext) } catch (_: Exception) {}
                }
                val extra = if (prefs.pawLinked) prefs.pawSelected else emptySet<String>()
                val cfg = prefs.buildCheckConfig(db, phone?.first, phone?.second, extraNames = extra)
                val res = JSONObject(App.py().callAttr("run_check", cfg.toString()).toString())
                if (res.optBoolean("ok")) {
                    val events = res.getJSONArray("events")
                    for (i in 0 until events.length())
                        Notifications.notifyEvent(applicationContext, events.getJSONObject(i), prefs)
                } else {
                    CrashLog.note(applicationContext, "service-run_check",
                        res.optString("error") + "\n" + res.optString("trace"))
                }
                if (prefs.pawLinked) {
                    try { Bridge.pushLocations(applicationContext, res.optJSONObject("locations")) } catch (_: Exception) {}
                }
                prefs.lastCheckTs = System.currentTimeMillis() / 1000
            } catch (e: Exception) {
                CrashLog.note(applicationContext, "service-loop", e.toString())
            } finally {
                try { if (wl.isHeld) wl.release() } catch (_: Exception) {}
            }
            delay(prefs.intervalSeconds.coerceAtLeast(60).toLong() * 1000)
        }
    }

    private fun startForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null)
                nm.createNotificationChannel(
                    NotificationChannel(CH, "Praćenje", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 0,
            Intent(this, MonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.monitoring_title))
            .setContentText(getString(R.string.monitoring_text))
            .addAction(0, getString(R.string.monitoring_stop), stop)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ServiceCompat.startForeground(this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else
                startForeground(NOTIF_ID, n)
        } catch (e: Exception) {
            CrashLog.note(this, "startForeground", e.toString())
        }
    }

    override fun onDestroy() { job?.cancel(); super.onDestroy() }

    companion object {
        const val CH = "fhg_monitor"
        const val NOTIF_ID = 42
        const val ACTION_STOP = "STOP"
        fun start(ctx: android.content.Context) {
            androidx.core.content.ContextCompat.startForegroundService(
                ctx, Intent(ctx, MonitorService::class.java))
            // Backup: WorkManager periodic (15-min floor) in case the OS kills the service.
            CheckWorker.schedule(ctx, 900)
        }
    }
}
