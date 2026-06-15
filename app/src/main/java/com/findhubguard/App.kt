package com.findhubguard

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.osmdroid.config.Configuration

class App : Application() {

    override fun onCreate() {
        super.onCreate()

        // Start the bundled Python runtime.
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        // Initialise the bridge with our writable files dir (for secrets.json + db).
        Python.getInstance()
            .getModule("app_bridge")
            .callAttr("init", filesDir.absolutePath)

        // osmdroid needs a user-agent + cache dir.
        Configuration.getInstance().userAgentValue = packageName

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "FindHub Guard",
                NotificationManager.IMPORTANCE_HIGH
            )
            ch.description = "Obavijesti o izlasku uređaja iz zone"
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    companion object {
        const val CHANNEL_ID = "findhub_guard_alerts"
        fun py() = Python.getInstance().getModule("app_bridge")
    }
}
