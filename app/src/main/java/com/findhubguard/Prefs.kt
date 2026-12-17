package com.findhubguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fhg", Context.MODE_PRIVATE)

    var intervalSeconds: Int
        get() = sp.getInt("interval", 1800)
        set(v) = sp.edit().putInt("interval", v).apply()

    var cooldownSeconds: Int
        get() = sp.getInt("cooldown", 1800)
        set(v) = sp.edit().putInt("cooldown", v).apply()

    var lastCheckTs: Long
        get() = sp.getLong("lastCheckTs", 0L)
        set(v) = sp.edit().putLong("lastCheckTs", v).apply()

    var monitoring: Boolean
        get() = sp.getBoolean("monitoring", false)
        set(v) = sp.edit().putBoolean("monitoring", v).apply()

    var language: String   // "" = system, "hr", "en"
        get() = sp.getString("lang", "") ?: ""
        set(v) = sp.edit().putString("lang", v).apply()

    /* ---------- Paw to Paw bridge (zasebna aplikacija) ---------- */
    var pawBase: String
        get() = sp.getString("pawBase", "https://paw-to-paw.com") ?: "https://paw-to-paw.com"
        set(v) = sp.edit().putString("pawBase", v).apply()
    var pawToken: String
        get() = sp.getString("pawToken", "") ?: ""
        set(v) = sp.edit().putString("pawToken", v).apply()
    var pawBridgeId: String
        get() = sp.getString("pawBridgeId", "") ?: ""
        set(v) = sp.edit().putString("pawBridgeId", v).apply()
    var pawLastSync: Long
        get() = sp.getLong("pawLastSync", 0L)
        set(v) = sp.edit().putLong("pawLastSync", v).apply()
    var pawLastError: String
        get() = sp.getString("pawLastError", "") ?: ""
        set(v) = sp.edit().putString("pawLastError", v).apply()
    // odabrani tagovi na Paw to Pawu (canonic_id) koje treba ažurirati
    var pawSelected: Set<String>
        get() = sp.getStringSet("pawSelected", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("pawSelected", v.toSet()).apply()
    // posljednje poslano vrijeme po tagu (izbjegava slanje istog izvještaja svaki ciklus)
    var pawLastFix: JSONObject
        get() = JSONObject(sp.getString("pawLastFix", "{}") ?: "{}")
        set(v) = sp.edit().putString("pawLastFix", v.toString()).apply()
    // neposlani fixovi kad nema interneta (JSONArray)
    var pawPending: JSONArray
        get() = JSONArray(sp.getString("pawPending", "[]") ?: "[]")
        set(v) = sp.edit().putString("pawPending", v.toString()).apply()
    // neposlane Find Hub obavijesti (JSONArray)
    var pawNotifPending: JSONArray
        get() = JSONArray(sp.getString("pawNotifPending", "[]") ?: "[]")
        set(v) = sp.edit().putString("pawNotifPending", v.toString()).apply()
    var pawPairedAt: Long
        get() = sp.getLong("pawPairedAt", 0L)
        set(v) = sp.edit().putLong("pawPairedAt", v).apply()
    val pawLinked: Boolean get() = pawToken.isNotEmpty()

    private fun allZones(): JSONObject = JSONObject(sp.getString("zones", "{}") ?: "{}")
    fun getZones(name: String): JSONArray = allZones().optJSONArray(name) ?: JSONArray()
    fun setZones(name: String, zones: JSONArray) {
        val a = allZones(); a.put(name, zones); sp.edit().putString("zones", a.toString()).apply()
    }

    private fun allMeta(): JSONObject = JSONObject(sp.getString("meta", "{}") ?: "{}")
    fun getMeta(name: String): JSONObject {
        val m = allMeta().optJSONObject(name) ?: JSONObject()
        if (!m.has("type")) m.put("type", "object")
        if (!m.has("species")) m.put("species", "")
        if (!m.has("notifyEnter")) m.put("notifyEnter", true)
        if (!m.has("notifyExit")) m.put("notifyExit", true)
        if (!m.has("soundEnter")) m.put("soundEnter", "")
        if (!m.has("soundExit")) m.put("soundExit", "")
        if (!m.has("leashEnabled")) m.put("leashEnabled", false)
        if (!m.has("leashMax")) m.put("leashMax", 100)
        if (!m.has("alertEvery")) m.put("alertEvery", 30)
        if (!m.has("icon")) m.put("icon", "builtin:ic_tracker_default")
        return m
    }
    fun setMeta(name: String, meta: JSONObject) {
        val a = allMeta(); a.put(name, meta); sp.edit().putString("meta", a.toString()).apply()
    }

    fun getIcon(name: String): String {
        return allMeta().optJSONObject(name)?.optString("icon", "builtin:ic_tracker_default")
            ?: "builtin:ic_tracker_default"
    }

    fun setIcon(name: String, icon: String) {
        val m = getMeta(name)
        m.put("icon", icon)
        setMeta(name, m)
    }

    fun emailJson(): JSONObject = JSONObject(sp.getString("email", "{}") ?: "{}")
    fun pushJson(): JSONObject = JSONObject(sp.getString("push", "{}") ?: "{}")

    fun buildCheckConfig(dbPath: String, phoneLat: Double? = null,
                         phoneLon: Double? = null, only: String? = null,
                         forceName: String? = null,
                         extraNames: Collection<String>? = null): JSONObject {
        val z = allZones()
        val trackers = JSONArray()
        val added = HashSet<String>()
        fun addTracker(name: String) {
            val zones = getZones(name)
            val meta = getMeta(name)
            val leash = JSONObject()
                .put("enabled", meta.optBoolean("leashEnabled", false))
                .put("max_distance_m", meta.optInt("leashMax", 100))
            trackers.put(JSONObject().apply { put("name", name); put("zones", zones); put("leash", leash)
                put("cooldown_seconds", meta.optInt("alertEvery", 30) * 60) })
            added.add(name)
        }
        for (name in z.keys()) {
            val zones = z.getJSONArray(name)
            val meta = getMeta(name)
            if (zones.length() == 0 && !meta.optBoolean("leashEnabled", false)) continue
            addTracker(name)
        }
        extraNames?.forEach { name -> if (name.isNotEmpty() && !added.contains(name)) addTracker(name) }
        if (forceName != null && !added.contains(forceName)) addTracker(forceName)
        return JSONObject().apply {
            put("db_path", dbPath)
            put("locate_timeout_seconds", 45)
            put("alert_cooldown_seconds", cooldownSeconds)
            put("trackers", trackers)
            put("email", emailJson())
            put("push", pushJson())
            if (phoneLat != null && phoneLon != null) { put("phone_lat", phoneLat); put("phone_lon", phoneLon) }
            if (only != null) put("only", only)
        }
    }
}
