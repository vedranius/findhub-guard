package com.findhubguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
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

/** Overview of all trackers + global event log + crash/error log. */
class LogActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        val overview = findViewById<TextView>(R.id.overview)
        val log = findViewById<TextView>(R.id.log)
        val crash = findViewById<TextView>(R.id.crash)
        val db = File(filesDir, "findhub_guard.db").absolutePath

        overview.text = getString(R.string.loading_overview)
        log.text = getString(R.string.loading_log)
        scope.launch {
            val ov = withContext(Dispatchers.IO) { JSONObject(App.py().callAttr("overview", db).toString()) }
            overview.text = buildOverview(ov)
            val hi = withContext(Dispatchers.IO) { JSONObject(App.py().callAttr("history_all", db, 5000).toString()) }
            log.text = buildLog(hi)
        }

        val header = "FindHub Guard v" + BuildConfig.VERSION_NAME
        fun refreshCrash() {
            val c = CrashLog.read(this)
            crash.text = header + "\n\n" + c.ifEmpty { getString(R.string.crash_empty) }
        }
        refreshCrash()
        findViewById<Button>(R.id.copyCrash).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("FindHub Guard log", header + "\n\n" + CrashLog.read(this)))
            Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.clearCrash).setOnClickListener { CrashLog.clear(this); refreshCrash() }
    }

    private fun t(ts: Long) = if (ts > 0) fmt.format(Date(ts * 1000)) else "—"

    private fun fmtDist(m: Double): String =
        if (m >= 1000) String.format(Locale.US, "%.1f km", m / 1000.0)
        else String.format(Locale.US, "%.0f m", m)

    private fun haversine(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(la1); val p2 = Math.toRadians(la2)
        val dp = Math.toRadians(la2 - la1); val dl = Math.toRadians(lo2 - lo1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) +
                Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)))
    }

    private fun buildOverview(ov: JSONObject): String {
        if (!ov.optBoolean("ok")) return "Greška: ${ov.optString("error")}"
        val arr = ov.optJSONArray("trackers") ?: return "Nema podataka."
        val phone = Loc.last(this)
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            sb.append("• ${o.optString("name")}")
            if (phone != null && !o.isNull("last_lat")) {
                val d = haversine(phone.first, phone.second, o.optDouble("last_lat"), o.optDouble("last_lon"))
                sb.append("   (${fmtDist(d)} od tebe)")
            }
            sb.append("\n")
            sb.append("   ping: ${t(o.optLong("last_time"))}")
            if (!o.isNull("last_lat")) sb.append("  (${o.optDouble("last_lat")}, ${o.optDouble("last_lon")})")
            sb.append("\n")
            o.optJSONObject("last_exit")?.let { sb.append("   izlaz: ${t(it.optLong("ts"))} — \"${it.optString("zone")}\"\n") }
            o.optJSONObject("last_enter")?.let { sb.append("   ulaz: ${t(it.optLong("ts"))} — \"${it.optString("zone")}\"\n") }
            sb.append("\n")
        }
        sb.append(getString(R.string.account_battery_note))
        return sb.toString().ifEmpty { "Nema trackera u logu." }
    }

    private fun buildLog(hi: JSONObject): String {
        if (!hi.optBoolean("ok")) return "Greška: ${hi.optString("error")}"
        val arr = hi.optJSONArray("events") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val type = e.optString("type")
            if (type == "ping") continue
            val sym = when (type) { "exit" -> "⚠ izlaz"; "enter" -> "➡ ulaz"; "leash" -> "⚠ leash"; else -> type }
            sb.append("${t(e.optLong("ts"))}  ${e.optString("name")}  $sym")
            val zone = e.optString("zone"); if (zone.isNotEmpty()) sb.append("  \"$zone\"")
            sb.append("\n")
        }
        return sb.toString().ifEmpty { "Još nema događaja." }
    }
}
