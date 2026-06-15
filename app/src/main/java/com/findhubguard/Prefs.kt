package com.findhubguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Simple SharedPreferences-backed config store. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fhg", Context.MODE_PRIVATE)

    var intervalSeconds: Int
        get() = sp.getInt("interval", 1800)
        set(v) = sp.edit().putInt("interval", v).apply()

    /** Map of trackerName -> {lat, lon, radius_m} stored as JSON. */
    fun getFences(): JSONObject =
        JSONObject(sp.getString("fences", "{}") ?: "{}")

    fun setFence(name: String, lat: Double, lon: Double, radiusM: Double) {
        val all = getFences()
        all.put(name, JSONObject().apply {
            put("lat", lat); put("lon", lon); put("radius_m", radiusM)
        })
        sp.edit().putString("fences", all.toString()).apply()
    }

    fun emailJson(): JSONObject = JSONObject(sp.getString("email", "{}") ?: "{}")
    fun setEmailJson(o: JSONObject) = sp.edit().putString("email", o.toString()).apply()

    fun pushJson(): JSONObject = JSONObject(sp.getString("push", "{}") ?: "{}")
    fun setPushJson(o: JSONObject) = sp.edit().putString("push", o.toString()).apply()

    /** Build the config JSON passed to app_bridge.run_check(). */
    fun buildCheckConfig(dbPath: String): JSONObject {
        val fences = getFences()
        val trackers = JSONArray()
        for (name in fences.keys()) {
            val f = fences.getJSONObject(name)
            trackers.put(JSONObject().apply {
                put("name", name)
                put("lat", f.getDouble("lat"))
                put("lon", f.getDouble("lon"))
                put("radius_m", f.getDouble("radius_m"))
            })
        }
        return JSONObject().apply {
            put("db_path", dbPath)
            put("locate_timeout_seconds", 60)
            put("alert_cooldown_seconds", 1800)
            put("trackers", trackers)
            put("email", emailJson())
            put("push", pushJson())
        }
    }
}
