package com.findhubguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Config store. Zones carry label/kind/alert flags; each tracker has meta + sounds. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fhg", Context.MODE_PRIVATE)

    var intervalSeconds: Int
        get() = sp.getInt("interval", 1800)
        set(v) = sp.edit().putInt("interval", v).apply()

    // ---- zones: { name: [ {lat,lon,radius_m,label,kind,alert_enter,alert_exit} ] }
    private fun allZones(): JSONObject = JSONObject(sp.getString("zones", "{}") ?: "{}")
    fun getZones(name: String): JSONArray = allZones().optJSONArray(name) ?: JSONArray()
    fun setZones(name: String, zones: JSONArray) {
        val a = allZones(); a.put(name, zones)
        sp.edit().putString("zones", a.toString()).apply()
    }

    // ---- per-tracker meta: type/species/notify toggles/sounds
    private fun allMeta(): JSONObject = JSONObject(sp.getString("meta", "{}") ?: "{}")
    fun getMeta(name: String): JSONObject {
        val m = allMeta().optJSONObject(name) ?: JSONObject()
        if (!m.has("type")) m.put("type", "object")        // object | pet
        if (!m.has("species")) m.put("species", "")        // pas | mačka | ...
        if (!m.has("notifyEnter")) m.put("notifyEnter", true)
        if (!m.has("notifyExit")) m.put("notifyExit", true)
        if (!m.has("soundEnter")) m.put("soundEnter", "")  // ringtone uri string
        if (!m.has("soundExit")) m.put("soundExit", "")
        return m
    }
    fun setMeta(name: String, meta: JSONObject) {
        val a = allMeta(); a.put(name, meta)
        sp.edit().putString("meta", a.toString()).apply()
    }

    fun emailJson(): JSONObject = JSONObject(sp.getString("email", "{}") ?: "{}")
    fun pushJson(): JSONObject = JSONObject(sp.getString("push", "{}") ?: "{}")

    fun buildCheckConfig(dbPath: String): JSONObject {
        val z = allZones()
        val trackers = JSONArray()
        for (name in z.keys()) {
            val zones = z.getJSONArray(name)
            if (zones.length() == 0) continue
            trackers.put(JSONObject().apply { put("name", name); put("zones", zones) })
        }
        return JSONObject().apply {
            put("db_path", dbPath)
            put("locate_timeout_seconds", 60)
            put("trackers", trackers)
            put("email", emailJson())
            put("push", pushJson())
        }
    }
}
