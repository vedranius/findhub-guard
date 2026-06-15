package com.findhubguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** SharedPreferences-backed config. Each tracker can have MULTIPLE geofence zones. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fhg", Context.MODE_PRIVATE)

    var intervalSeconds: Int
        get() = sp.getInt("interval", 1800)
        set(v) = sp.edit().putInt("interval", v).apply()

    /** All zones: { trackerName: [ {lat,lon,radius_m}, ... ] }. */
    private fun all(): JSONObject = JSONObject(sp.getString("zones", "{}") ?: "{}")

    fun getZones(name: String): JSONArray = all().optJSONArray(name) ?: JSONArray()

    fun setZones(name: String, zones: JSONArray) {
        val a = all(); a.put(name, zones)
        sp.edit().putString("zones", a.toString()).apply()
    }

    fun emailJson(): JSONObject = JSONObject(sp.getString("email", "{}") ?: "{}")
    fun pushJson(): JSONObject = JSONObject(sp.getString("push", "{}") ?: "{}")

    /** Config for app_bridge.run_check(): trackers with their zone lists. */
    fun buildCheckConfig(dbPath: String): JSONObject {
        val a = all()
        val trackers = JSONArray()
        for (name in a.keys()) {
            val zones = a.getJSONArray(name)
            if (zones.length() == 0) continue
            trackers.put(JSONObject().apply {
                put("name", name)
                put("zones", zones)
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
