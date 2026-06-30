package com.findhubguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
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
    private var highlight: Marker? = null
    private var customStart: Long = 0L
    private var customEnd: Long = System.currentTimeMillis() / 1000
    private var customRangeActive = false
    private var allArr: org.json.JSONArray? = null
    private var allPts: List<GeoPoint>? = null
    private var pageOffset = 0
    private val PAGE_SIZE = 100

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
            getString(R.string.period_30d), getString(R.string.period_all),
            getString(R.string.period_custom))
        periodSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, periods)

        findViewById<Button>(R.id.refresh).setOnClickListener { draw() }

        periodSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos == periods.size - 1 && !customRangeActive) {
                    showDateRangePicker()
                } else {
                    draw()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val preset = intent.getStringExtra("name")
        info.text = getString(R.string.loading_trackers)
        scope.launch {
            val res = withContext(Dispatchers.IO) { JSONObject(App.py().callAttr("list_trackers").toString()) }
            if (res.optBoolean("ok")) {
                val arr = res.getJSONArray("trackers")
                trackerNames = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
                trackerSpinner.adapter = ArrayAdapter(this@TimelineActivity,
                    android.R.layout.simple_spinner_dropdown_item, trackerNames)
                trackerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = draw()
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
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
            0 -> Pair(startToday, now)
            1 -> Pair(startToday - day, startToday)
            2 -> Pair(startToday - 2 * day, startToday - day)
            3 -> Pair(now - 7 * day, now)
            4 -> Pair(now - 30 * day, now)
            5 -> Pair(0L, now)
            6 -> if (customRangeActive) Pair(customStart, customEnd) else Pair(now - 7 * day, now)
            else -> Pair(0L, now)
        }
    }

    private fun showDateRangePicker() {
        val cal = Calendar.getInstance()
        val startCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -7) }

        val endDateSet = android.app.DatePickerDialog.OnDateSetListener { _, y, m, d ->
            cal.set(y, m, d, 23, 59, 59)
            customEnd = cal.timeInMillis / 1000
            customRangeActive = true
            draw()
        }
        val startDateSet = android.app.DatePickerDialog.OnDateSetListener { _, y, m, d ->
            cal.set(y, m, d, 0, 0, 0)
            customStart = cal.timeInMillis / 1000
            android.app.DatePickerDialog(this, endDateSet,
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        android.app.DatePickerDialog(this, startDateSet,
            startCal.get(Calendar.YEAR), startCal.get(Calendar.MONTH), startCal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun draw() {
        val name = trackerSpinner.selectedItem as? String ?: return
        val (since, until) = periodRange()
        val db = File(filesDir, "findhub_guard.db").absolutePath
        info.text = getString(R.string.loading_timeline)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("timeline", db, name, since, until).toString())
            }
            line?.let { map.overlays.remove(it) }
            markers.forEach { map.overlays.remove(it) }
            markers.clear()
            highlight?.let { map.overlays.remove(it) }
            highlight = null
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
            info.text = getString(R.string.timeline_count, pts.size) + " • " + getString(R.string.timeline_hint)
            buildPointsList(arr, pts)
            // Zoom + markers only after the map has been laid out, else osmdroid crashes.
            map.post {
                try {
                    addMarker(pts.first(), getString(R.string.timeline_start), arr.getJSONObject(0).getLong("ts"))
                    addMarker(pts.last(), getString(R.string.timeline_end), arr.getJSONObject(arr.length() - 1).getLong("ts"))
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

    /** List of every check (newest first): time + exact location, tap = show on
     *  map, long-press = copy the coordinates. Paginated. */
    private fun buildPointsList(arr: org.json.JSONArray, pts: List<GeoPoint>) {
        allArr = arr
        allPts = pts
        pageOffset = 0
        renderPage()
    }

    private fun renderPage() {
        val arr = allArr ?: return
        val container = findViewById<LinearLayout>(R.id.points)
        container.removeAllViews()
        val total = arr.length()
        val start = maxOf(0, total - pageOffset - PAGE_SIZE)
        val end = total - pageOffset
        if (start > 0) {
            val note = TextView(this)
            note.text = getString(R.string.timeline_truncated, start, total)
            note.setPadding(8, 8, 8, 8)
            container.addView(note)
        }
        var i = end - 1
        var shown = 0
        while (i >= start && shown < PAGE_SIZE) {
            val o = arr.getJSONObject(i)
            val lat = o.getDouble("lat"); val lon = o.getDouble("lon"); val ts = o.getLong("ts")
            val p = GeoPoint(lat, lon)
            val coords = String.format(Locale.US, "%.6f, %.6f", lat, lon)
            val row = TextView(this)
            row.text = "${fmt.format(Date(ts * 1000))}   $coords"
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            row.setPadding(10, 14, 10, 14)
            row.isClickable = true
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            row.setBackgroundResource(tv.resourceId)
            row.setOnClickListener { focusPoint(p, ts) }
            row.setOnLongClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("location", coords))
                Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
                true
            }
            container.addView(row)
            i--; shown++
        }
        if (start > 0) {
            val btn = Button(this)
            btn.text = getString(R.string.load_more)
            btn.setOnClickListener { pageOffset += PAGE_SIZE; renderPage() }
            container.addView(btn)
        }
    }

    private fun focusPoint(p: GeoPoint, ts: Long) {
        if (highlight == null) {
            try { highlight = Marker(map) } catch (e: Exception) { return }
            highlight!!.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            map.overlays.add(highlight)
        }
        highlight!!.position = p
        highlight!!.title = fmt.format(Date(ts * 1000))
        map.controller.animateTo(p)
        map.controller.setZoom(18.0)
        try { highlight!!.showInfoWindow() } catch (_: Exception) {}
        map.invalidate()
    }

    private fun addMarker(p: GeoPoint, label: String, ts: Long) {
        // Guard: map.getRepository() is null until the view has been laid out.
        // Creating a Marker before that crashes with a NullPointerException.
        if (map.width == 0 || map.height == 0) return
        try {
            val m = Marker(map); m.position = p; m.title = "$label  ${fmt.format(Date(ts * 1000))}"
            markers.add(m); map.overlays.add(m)
        } catch (_: Exception) { /* map not ready yet — skip marker */ }
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { super.onPause(); map.onPause() }
}
