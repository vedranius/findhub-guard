package com.findhubguard

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Overview of all trackers + global event log. */
class LogActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        val overview = findViewById<TextView>(R.id.overview)
        val log = findViewById<TextView>(R.id.log)
        val db = File(filesDir, "findhub_guard.db").absolutePath

        scope.launch {
            val ov = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("overview", db).toString())
            }
            overview.text = buildOverview(ov)

            val hi = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("history_all", db, 200).toString())
            }
            log.text = buildLog(hi)
        }
    }

    private fun t(ts: Long) = if (ts > 0) fmt.format(Date(ts * 1000)) else "—"

    private fun buildOverview(ov: JSONObject): String {
        if (!ov.optBoolean("ok")) return "Greška: ${ov.optString("error")}"
        val arr = ov.optJSONArray("trackers") ?: return "Nema podataka."
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            sb.append("• ${o.optString("name")}\n")
            sb.append("   Zadnji ping: ${t(o.optLong("last_time"))}")
            if (!o.isNull("last_lat"))
                sb.append("  (${o.optDouble("last_lat")}, ${o.optDouble("last_lon")})")
            sb.append("\n")
            o.optJSONObject("last_exit")?.let {
                sb.append("   Zadnji izlaz: ${t(it.optLong("ts"))} — \"${it.optString("zone")}\"\n")
            }
            o.optJSONObject("last_enter")?.let {
                sb.append("   Zadnji ulaz: ${t(it.optLong("ts"))} — \"${it.optString("zone")}\"\n")
            }
            sb.append("\n")
        }
        return sb.toString().ifEmpty { "Nema trackera u logu." }
    }

    private fun buildLog(hi: JSONObject): String {
        if (!hi.optBoolean("ok")) return "Greška: ${hi.optString("error")}"
        val arr = hi.optJSONArray("events") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val type = e.optString("type")
            if (type == "ping") continue   // skip pings in the textual log
            val sym = when (type) { "exit" -> "⚠ izlaz"; "enter" -> "➡ ulaz"; else -> type }
            sb.append("${t(e.optLong("ts"))}  ${e.optString("name")}  $sym")
            val zone = e.optString("zone")
            if (zone.isNotEmpty()) sb.append("  \"$zone\"")
            sb.append("\n")
        }
        return sb.toString().ifEmpty { "Još nema događaja." }
    }
}
