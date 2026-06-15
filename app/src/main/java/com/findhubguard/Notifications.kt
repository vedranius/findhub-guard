package com.findhubguard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONObject

/** Per-tracker, per-event notification channels with custom sounds. */
object Notifications {

    private fun safe(s: String) = s.filter { it.isLetterOrDigit() }.ifEmpty { "x" }
    private fun channelId(name: String, type: String) = "t_${safe(name)}_$type"

    private fun soundUri(meta: JSONObject, type: String): Uri {
        val s = if (type == "enter") meta.optString("soundEnter") else meta.optString("soundExit")
        return if (s.isNullOrEmpty()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
               else Uri.parse(s)
    }

    /** Create or recreate the channel so the chosen sound takes effect (O+). */
    fun applyChannel(ctx: Context, name: String, type: String, meta: JSONObject) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val id = channelId(name, type)
        nm.deleteNotificationChannel(id)
        val label = "${name} • ${if (type == "enter") "ulaz" else "izlaz"}"
        val ch = NotificationChannel(id, label, NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(soundUri(meta, type),
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        nm.createNotificationChannel(ch)
    }

    private fun ensureChannel(ctx: Context, name: String, type: String, meta: JSONObject) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(channelId(name, type)) == null)
            applyChannel(ctx, name, type, meta)
    }

    fun notifyEvent(ctx: Context, ev: JSONObject, prefs: Prefs) {
        val name = ev.optString("name")
        val type = ev.optString("type")               // enter | exit
        if (type != "enter" && type != "exit") return
        val meta = prefs.getMeta(name)
        if (type == "enter" && !meta.optBoolean("notifyEnter", true)) return
        if (type == "exit" && !meta.optBoolean("notifyExit", true)) return

        ensureChannel(ctx, name, type, meta)
        val zone = ev.optString("zone")
        val nogo = ev.optString("kind") == "nogo"
        val icon = if (type == "exit" || nogo) "⚠" else "➡"
        val verb = if (type == "enter") "ušao u" else "izašao iz"
        val title = "$icon $name ${verb} zonu \"$zone\""
        val text = "${ev.optDouble("lat")}, ${ev.optDouble("lon")}"

        val b = NotificationCompat.Builder(ctx, channelId(name, type))
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${ev.optString("maps")}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            b.setSound(soundUri(meta, type))

        ctx.getSystemService(NotificationManager::class.java)
            .notify((name + zone + type).hashCode(), b.build())
    }
}
