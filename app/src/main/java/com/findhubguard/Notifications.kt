package com.findhubguard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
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

    fun applyChannel(ctx: Context, name: String, type: String, meta: JSONObject) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val id = channelId(name, type)
        nm.deleteNotificationChannel(id)
        val ch = NotificationChannel(id, "$name • $type", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(soundUri(meta, type),
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        nm.createNotificationChannel(ch)
    }

    private fun ensureChannel(ctx: Context, name: String, type: String, meta: JSONObject) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(channelId(name, type)) == null) applyChannel(ctx, name, type, meta)
    }

    fun notifyEvent(ctx: Context, ev: JSONObject, prefs: Prefs) {
        val name = ev.optString("name")
        val type = ev.optString("type")            // enter | exit | leash
        if (type !in listOf("enter", "exit", "leash")) return
        val meta = prefs.getMeta(name)
        if (type == "enter" && !meta.optBoolean("notifyEnter", true)) return
        if (type == "exit" && !meta.optBoolean("notifyExit", true)) return

        // leash reuses the "exit" sound channel theme
        val chType = if (type == "enter") "enter" else "exit"
        ensureChannel(ctx, name, chType, meta)

        val zone = ev.optString("zone")
        val nogo = ev.optString("kind") == "nogo"
        val title = when (type) {
            "enter" -> "${if (nogo) "⚠" else "➡"} $name → \"$zone\""
            "exit"  -> "⚠ $name ← \"$zone\""
            else    -> "⚠ $name — ${ev.optInt("distance")} m"
        }
        val text = "${ev.optDouble("lat")}, ${ev.optDouble("lon")}"

        val lat = ev.optDouble("lat"); val lon = ev.optDouble("lon")
        val mapsUrl = "https://maps.google.com/?q=$lat,$lon"
        val open = PendingIntent.getActivity(ctx, (name + zone + type).hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse(mapsUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(ctx, channelId(name, chType))
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentIntent(open)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${ev.optString("maps")}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) b.setSound(soundUri(meta, chType))

        ctx.getSystemService(NotificationManager::class.java)
            .notify((name + zone + type).hashCode(), b.build())
    }
}
