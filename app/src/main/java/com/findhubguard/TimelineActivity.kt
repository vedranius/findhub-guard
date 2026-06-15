package com.findhubguard

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Movement timeline for a tracker over a chosen period. */
class TimelineActivity : AppCompatActivity() {

    private lateinit var map: MapView
    private lateinit var trackerSpinner: Spinner
    private lateinit var periodSpinner: Spinner
    private lateinit var info: TextView
    private val scope = CoroutineScope(Dispatchers.Main)
    private val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault())
    private var trackerNames = listOf<String>()
    private var line: Polyline? = null
    private val markers = mutableListOf<Marker>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_timeline)
        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(13.0)
        trackerSpinner = findViewById(R.id.trackerSpinner)
        periodSpinner = findViewById(R.id.periodSpinner)
        info = findViewById(R.id.info)

        val periods = listOf(
            getString(R.string.period_today), getString(R.string.period_yesterday),
            getString(R.string.period_day2), getString(R.string.period_7d),
            getString(R.string.period_30d), getString(R.string.period_all))
        periodSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, periods)

        findViewById<Button>(R.id.refresh).setOnClickListener { draw() }

        val redraw = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = draw()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        periodSpinner.onItemSelectedListener = redraw

        val preset = intent.getStringExtra("name")
        scope.launch {
            val res = withContext(Dispatchers.IO) { JSONObject(App.py().callAttr("list_trackers").toString()) }
            if (res.optBoolean("ok")) {
                val arr = res.getJSONArray("trackers")
                trackerNames = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
                trackerSpinner.adapter = ArrayAdapter(this@TimelineActivity,
                    android.R.layout.simple_spinner_dropdown_item, trackerNames)
                trackerSpinner.onItemSelectedListener = redraw
                if (preset != null && trackerNames.contains(preset))
                    trackerSpinner.setSelection(trackerNames.indexOf(preset))
                draw()
            }
        }
    }

    private fun periodRange(): Pair<Long, Long> {
        val now = System.currentTimeMillis() / 1000
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val startToday = cal.timeInMillis / 1000
        val day = 86400L
        return when (periodSpinner.selectedItemPosition) {
            0 -> Pair(startToday, now)                       // today
            1 -> Pair(startToday - day, startToday)          // yesterday
            2 -> Pair(startToday - 2 * day, startToday - day)// day before
            3 -> Pair(now - 7 * day, now)                    // last 7 days
            4 -> Pair(now - 30 * day, now)                   // last 30 days
            else -> Pair(0L, now)                            // all
        }
    }

    private fun draw() {
        val name = trackerSpinner.selectedItem as? String ?: return
        val (since, until) = periodRange()
        val db = File(filesDir, "findhub_guard.db").absolutePath
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("timeline", db, name, since, until).toString())
            }
            line?.let { map.overlays.remove(it) }
            markers.forEach { map.overlays.remove(it) }
            markers.clear()
            if (!res.optBoolean("ok")) {
                CrashLog.note(this@TimelineActivity, "timeline", res.optString("error") + "\n" + res.optString("trace"))
                info.text = res.optString("error"); return@launch
            }
            val arr = res.getJSONArray("points")
            val pts = ArrayList<GeoPoint>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i); pts.add(GeoPoint(o.getDouble("lat"), o.getDouble("lon")))
            }
            if (pts.isEmpty()) { info.text = getString(R.string.timeline_empty); map.invalidate(); return@launch }
            if (pts.size >= 2) {
                val pl = Polyline().apply { setPoints(pts); outlinePaint.strokeWidth = 6f; outlinePaint.color = 0xFF3949AB.toInt() }
                line = pl; map.overlays.add(pl)
            }
            addMarker(pts.first(), getString(R.string.timeline_start), arr.getJSONObject(0).getLong("ts"))
            addMarker(pts.last(), getString(R.string.timeline_end), arr.getJSONObject(arr.length() - 1).getLong("ts"))
            info.text = getString(R.string.timeline_count, pts.size)
            // Zoom only after the map has been laid out, else osmdroid can crash.
            map.post {
                try {
                    if (pts.size >= 2) map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), true, 100)
                    else { map.controller.setZoom(16.0); map.controller.setCenter(pts.first()) }
                } catch (e: Exception) {
                    map.controller.setCenter(pts.first())
                    CrashLog.note(this@TimelineActivity, "timeline-zoom", e.toString())
                }
                map.invalidate()
            }
        }
    }

    private fun addMarker(p: GeoPoint, label: String, ts: Long) {
        val m = Marker(map); m.position = p; m.title = "$label  ${fmt.format(Date(ts * 1000))}"
        markers.add(m); map.overlays.add(m)
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { super.onPause(); map.onPause() }
}
