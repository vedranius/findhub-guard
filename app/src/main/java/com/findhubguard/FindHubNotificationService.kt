package com.findhubguard

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Opcionalno preslikavanje Google Find Hub obavijesti u Paw to Paw.
 * Cita samo obavijesti aplikacije Find Hub (com.google.android.apps.adm) i salje
 * naslov/tekst preko bridgea; lokacije i dalje dolaze isključivo preko Google mreže.
 */
class FindHubNotificationService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val s = sbn ?: return
        if (s.packageName !in WATCHED) return
        val n = s.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString())?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val app = applicationContext
        Thread {
            try {
                val prefs = Prefs(app)
                if (prefs.pawLinked) {
                    Bridge.queueNotification(app, title, text, if (s.postTime > 0) s.postTime else System.currentTimeMillis())
                    Bridge.flushNotifications(app)
                }
            } catch (_: Exception) {}
        }.start()
    }

    companion object {
        private val WATCHED = setOf("com.google.android.apps.adm")
        fun isEnabled(ctx: Context): Boolean {
            val cn = ComponentName(ctx, FindHubNotificationService::class.java)
            val full = cn.flattenToString()
            val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
            return s.split(":").any { it.equals(full, true) || it.equals(cn.flattenToShortString(), true) }
        }
        fun openSettings(ctx: Context) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
    }
}
