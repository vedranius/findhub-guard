package com.findhubguard

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.osmdroid.config.Configuration

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // Apply saved app language (per-app locale, AndroidX).
        val lang = getSharedPreferences("fhg", MODE_PRIVATE).getString("lang", "") ?: ""
        if (lang.isNotEmpty())
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))

        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        Python.getInstance().getModule("app_bridge").callAttr("init", filesDir.absolutePath)

        Configuration.getInstance().userAgentValue = packageName

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "FindHub Guard", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }
    companion object {
        const val CHANNEL_ID = "findhub_guard_alerts"
        fun py() = Python.getInstance().getModule("app_bridge")
    }
}
