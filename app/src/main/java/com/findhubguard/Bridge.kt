package com.findhubguard

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Paw to Paw bridge: pairing with a Paw to Paw household, syncing the list of
 * Find Hub tags from this Google account, refreshing which tags are assigned
 * to dogs, and forwarding fresh locations with a persistent offline queue.
 * Google credentials never leave this device; only the bridge token is stored.
 */
object Bridge {

    private fun norm(base: String): String {
        var b = base.trim().trimEnd('/')
        if (!b.startsWith("http://") && !b.startsWith("https://")) b = "https://$b"
        return b
    }

    private fun request(ctx: Context, method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        val prefs = Prefs(ctx)
        val url = URL(norm(prefs.pawBase) + path)
        val c = url.openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 20_000
            c.readTimeout = 25_000
            c.setRequestProperty("Accept", "application/json")
            if (auth) c.setRequestProperty("Authorization", "Bearer " + prefs.pawToken)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else (c.errorStream ?: c.inputStream)
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            val j = try { JSONObject(text) } catch (e: Exception) { JSONObject().put("ok", false).put("error", "HTTP $code") }
            if (code !in 200..299) {
                if (!j.has("error")) j.put("error", "HTTP $code")
                j.put("ok", false)
            }
            return j
        } finally {
            try { c.disconnect() } catch (_: Exception) {}
        }
    }

    fun localTrackers(): List<Pair<String, String>> {
        return try {
            val j = JSONObject(App.py().callAttr("list_trackers").toString())
            if (!j.optBoolean("ok")) return emptyList()
            val a = j.optJSONArray("trackers") ?: return emptyList()
            val out = ArrayList<Pair<String, String>>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val n = o.optString("name")
                val id = o.optString("id")
                if (n.isNotEmpty() && id.isNotEmpty()) out.add(Pair(n, id))
            }
            out
        } catch (e: Exception) { emptyList() }
    }

    /** Upari s kodom iz Paw to Pawa. Vraca JSON {ok, bridgeId, token} ili {ok:false, error}. */
    fun pair(ctx: Context, base: String, code: String): JSONObject {
        val prefs = Prefs(ctx)
        val clean = code.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (clean.isEmpty()) return JSONObject().put("ok", false).put("error", "Unesi kod iz Paw to Pawa")
        prefs.pawBase = norm(base)
        val body = JSONObject().put("code", clean).put("name", Build.MODEL ?: "Android")
        return try {
            val j = request(ctx, "POST", "/api/track/findhub/pair", body, auth = false)
            if (j.optBoolean("ok")) {
                prefs.pawToken = j.optString("token")
                prefs.pawBridgeId = j.optString("bridgeId")
                prefs.pawPairedAt = System.currentTimeMillis()
                prefs.pawLastError = ""
                prefs.pawSelected = emptySet()
                prefs.pawLastFix = JSONObject()
                prefs.pawPending = JSONArray()
            }
            j
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.localizedMessage ?: "Mrežna greška")
        }
    }

    fun unpair(ctx: Context) {
        val p = Prefs(ctx)
        p.pawToken = ""
        p.pawBridgeId = ""
        p.pawSelected = emptySet()
        p.pawLastSync = 0L
        p.pawLastError = ""
        p.pawLastFix = JSONObject()
        p.pawPending = JSONArray()
        p.pawNotifPending = JSONArray()
    }

    private fun selectedFrom(j: JSONObject): Set<String> {
        val out = HashSet<String>()
        val a = j.optJSONArray("selected") ?: return out
        for (i in 0 until a.length()) { val s = a.optString(i); if (s.isNotEmpty()) out.add(s) }
        return out
    }

    /** Posalji popis svih tagova s Google racuna i dohvati koje je vlasnik odabrao u Paw to Pawu. */
    fun syncDevices(ctx: Context, trackers: List<Pair<String, String>>): Set<String>? {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked) return null
        return try {
            val arr = JSONArray()
            for ((name, id) in trackers) arr.put(JSONObject().put("id", id).put("name", name))
            val j = request(ctx, "POST", "/api/track/findhub/devices", JSONObject().put("tags", arr).put("name", Build.MODEL ?: "Android"))
            if (!j.optBoolean("ok")) { prefs.pawLastError = j.optString("error", "Greška"); return null }
            val sel = selectedFrom(j)
            prefs.pawSelected = sel
            prefs.pawLastSync = System.currentTimeMillis()
            prefs.pawLastError = ""
            sel
        } catch (e: Exception) {
            prefs.pawLastError = e.localizedMessage ?: "Mrežna greška"
            null
        }
    }

    /** Osvježi popis uredaja i odabir: svakih 10 min pošalji sve tagove, inače samo dohvati odabir. */
    fun ensureFresh(ctx: Context) {
        val p = Prefs(ctx)
        if (!p.pawLinked) return
        if (System.currentTimeMillis() - p.pawLastSync > 10 * 60 * 1000L) syncDevices(ctx, localTrackers())
        else refreshSelected(ctx)
    }

    /** Dohvati samo trenutni odabir tagova (bez slanja popisa uredaja). */
    fun refreshSelected(ctx: Context): Set<String>? {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked) return null
        return try {
            val j = request(ctx, "GET", "/api/track/findhub/status")
            if (!j.optBoolean("ok")) { prefs.pawLastError = j.optString("error", "Greška"); return null }
            val sel = selectedFrom(j)
            prefs.pawSelected = sel
            prefs.pawLastSync = System.currentTimeMillis()
            prefs.pawLastError = ""
            sel
        } catch (e: Exception) {
            prefs.pawLastError = e.localizedMessage ?: "Mrežna greška"
            null
        }
    }

    /** Posalji sve fixove iz rezultata run_check koji su svježi i još nisu poslani. */
    fun pushLocations(ctx: Context, locations: JSONObject?) {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked || locations == null) return
        val sel = prefs.pawSelected
        if (sel.isEmpty()) return
        val pending = prefs.pawPending
        val lastFix = prefs.pawLastFix
        var changed = false
        val keys = locations.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val lo = locations.optJSONObject(key) ?: continue
            if (lo.optBoolean("stale", false)) continue
            val id = lo.optString("id")
            if (id.isEmpty() || !sel.contains(id)) continue
            val time = lo.optLong("time")
            val lat = lo.optDouble("lat", Double.NaN)
            val lon = lo.optDouble("lon", Double.NaN)
            if (time <= 0 || !lat.isFinite() || !lon.isFinite()) continue
            if (lastFix.optLong(id, 0L) >= time) continue
            val fix = JSONObject().apply {
                put("tag", id)
                put("name", lo.optString("name", key))
                put("lat", lat)
                put("lon", lon)
                put("t", time)
                put("acc", lo.optInt("accuracy", 0))
            }
            pending.put(fix)
            lastFix.put(id, time)
            changed = true
        }
        if (changed) {
            // Ogranici red na 300 najsvjezijih zapisa da popis ne raste zauvijek.
            val trimmed = JSONArray()
            val start = maxOf(0, pending.length() - 300)
            for (i in start until pending.length()) trimmed.put(pending.get(i))
            prefs.pawPending = trimmed
            prefs.pawLastFix = lastFix
        }
        flush(ctx)
    }

    /** Posalji red cekanja; ako nema mreze ostaje za sljedeci ciklus. */
    fun flush(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked) return
        val pending = prefs.pawPending
        if (pending.length() > 0) {
            val chunk = JSONArray()
            for (i in 0 until minOf(pending.length(), 100)) chunk.put(pending.get(i))
            try {
                val j = request(ctx, "POST", "/api/track/findhub/ingest", JSONObject().put("fixes", chunk))
                if (j.optBoolean("ok")) {
                    val rest = JSONArray()
                    for (i in chunk.length() until pending.length()) rest.put(pending.get(i))
                    prefs.pawPending = rest
                    prefs.pawLastSync = System.currentTimeMillis()
                    prefs.pawLastError = ""
                } else {
                    prefs.pawLastError = j.optString("error", "Greška")
                }
            } catch (e: Exception) {
                prefs.pawLastError = e.localizedMessage ?: "Mrežna greška"
            }
        }
        flushNotifications(ctx)
    }

    /** Dodaj preslikanu Find Hub obavijest u red (bez duplikata u kratkom vremenu). */
    fun queueNotification(ctx: Context, title: String, body: String, timeMs: Long) {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked) return
        val pending = prefs.pawNotifPending
        for (i in 0 until pending.length()) {
            val o = pending.optJSONObject(i) ?: continue
            if (o.optString("title") == title && o.optString("body") == body && kotlin.math.abs(o.optLong("t") - timeMs) < 2500) return
        }
        pending.put(JSONObject().apply { put("t", timeMs); put("title", title); put("body", body) })
        val trimmed = JSONArray()
        val start = maxOf(0, pending.length() - 30)
        for (i in start until pending.length()) trimmed.put(pending.get(i))
        prefs.pawNotifPending = trimmed
    }

    /** Posalji preslikane Find Hub obavijesti u Paw to Paw. */
    fun flushNotifications(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.pawLinked) return
        val pending = prefs.pawNotifPending
        if (pending.length() == 0) return
        val chunk = JSONArray()
        for (i in 0 until minOf(pending.length(), 10)) chunk.put(pending.get(i))
        try {
            val j = request(ctx, "POST", "/api/track/findhub/notif", JSONObject().put("events", chunk))
            if (!j.optBoolean("ok")) return
            val rest = JSONArray()
            for (i in chunk.length() until pending.length()) rest.put(pending.get(i))
            prefs.pawNotifPending = rest
            prefs.pawLastSync = System.currentTimeMillis()
        } catch (_: Exception) {}
    }
}
