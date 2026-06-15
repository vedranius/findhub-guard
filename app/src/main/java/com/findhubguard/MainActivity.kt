package com.findhubguard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.location.Geocoder
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var map: MapView
    private lateinit var spinner: Spinner
    private lateinit var search: EditText
    private lateinit var radiusBar: SeekBar
    private lateinit var intervalBar: SeekBar
    private lateinit var radiusLabel: TextView
    private lateinit var intervalLabel: TextView
    private lateinit var zonesLabel: TextView
    private lateinit var info: TextView
    private lateinit var prefs: Prefs

    private val scope = CoroutineScope(Dispatchers.Main)
    private var center = GeoPoint(45.8150, 15.9819)
    private var radiusM = 200.0
    private var trackerNames = listOf<String>()
    private val workingZones = mutableListOf<DoubleArray>()   // [lat, lon, radius]
    private val zoneOverlays = mutableListOf<Polygon>()
    private var locatedMarker: Marker? = null
    private val lastLocated = HashMap<String, GeoPoint>()
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        if (Build.VERSION.SDK_INT >= 33) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(15.0)
        map.controller.setCenter(center)

        spinner = findViewById(R.id.spinner)
        search = findViewById(R.id.search)
        radiusBar = findViewById(R.id.radius)
        intervalBar = findViewById(R.id.interval)
        radiusLabel = findViewById(R.id.radiusLabel)
        intervalLabel = findViewById(R.id.intervalLabel)
        zonesLabel = findViewById(R.id.zonesLabel)
        info = findViewById(R.id.info)

        radiusBar.max = 4950
        radiusBar.progress = (radiusM - 50).toInt()
        intervalBar.max = 345
        intervalBar.progress = (prefs.intervalSeconds / 60 - 15).coerceIn(0, 345)
        updateLabels()

        radiusBar.setOnSeekBarChangeListener(bar { radiusM = (50 + radiusBar.progress).toDouble(); updateLabels() })
        intervalBar.setOnSeekBarChangeListener(bar { updateLabels() })

        findViewById<Button>(R.id.btnSearch).setOnClickListener { doSearch() }
        findViewById<Button>(R.id.addZone).setOnClickListener { addZoneAtCenter() }
        findViewById<Button>(R.id.undoZone).setOnClickListener { removeLastZone() }
        findViewById<Button>(R.id.checkNow).setOnClickListener { checkNow() }
        findViewById<Button>(R.id.ring).setOnClickListener { ring(true) }
        findViewById<Button>(R.id.ring).setOnLongClickListener { ring(false); true }
        findViewById<Button>(R.id.navigate).setOnClickListener { navigate() }
        findViewById<Button>(R.id.save).setOnClickListener { save() }

        loadTrackers()
    }

    private fun intervalMinutes() = 15 + intervalBar.progress

    private fun updateLabels() {
        radiusLabel.text = getString(R.string.radius_fmt, radiusM.toInt())
        intervalLabel.text = getString(R.string.interval_fmt, intervalMinutes())
        zonesLabel.text = getString(R.string.zones_fmt, workingZones.size)
    }

    private fun drawZones() {
        zoneOverlays.forEach { map.overlays.remove(it) }
        zoneOverlays.clear()
        for (z in workingZones) {
            val c = Polygon().apply {
                points = Polygon.pointsAsCircle(GeoPoint(z[0], z[1]), z[2])
                fillPaint.color = 0x3300897B
                outlinePaint.color = 0xFF00897B.toInt()
                outlinePaint.strokeWidth = 4f
            }
            zoneOverlays.add(c)
            map.overlays.add(c)
        }
        map.invalidate()
    }

    private fun addZoneAtCenter() {
        val c = map.mapCenter
        workingZones.add(doubleArrayOf(c.latitude, c.longitude, radiusM))
        drawZones(); updateLabels()
    }

    private fun removeLastZone() {
        if (workingZones.isNotEmpty()) { workingZones.removeAt(workingZones.size - 1); drawZones(); updateLabels() }
    }

    private fun loadTrackers() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("list_trackers").toString())
            }
            if (!res.optBoolean("ok")) {
                Toast.makeText(this@MainActivity,
                    getString(R.string.tracker_error, res.optString("error")), Toast.LENGTH_LONG).show()
                return@launch
            }
            val arr = res.getJSONArray("trackers")
            trackerNames = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
            spinner.adapter = ArrayAdapter(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item, trackerNames)
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                    onTrackerSelected(trackerNames[pos])
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
            if (trackerNames.isNotEmpty()) onTrackerSelected(trackerNames[0])
        }
    }

    private fun onTrackerSelected(name: String) {
        workingZones.clear()
        val arr = prefs.getZones(name)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            workingZones.add(doubleArrayOf(o.getDouble("lat"), o.getDouble("lon"), o.getDouble("radius_m")))
        }
        drawZones(); updateLabels()
        locatedMarker?.let { map.overlays.remove(it); locatedMarker = null }
        val p = lastLocated[name]
        info.text = if (p != null) "${p.latitude}, ${p.longitude}"
                    else getString(R.string.no_location_yet)
        if (workingZones.isNotEmpty()) {
            map.controller.setCenter(GeoPoint(workingZones[0][0], workingZones[0][1]))
        } else if (p != null) {
            map.controller.setCenter(p)
        }
    }

    private fun selectedTracker(): String? =
        (spinner.selectedItem as? String) ?: trackerNames.firstOrNull()

    private fun checkNow() {
        val name = selectedTracker() ?: return
        info.text = getString(R.string.locating)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("locate_now", name).toString())
            }
            if (!res.optBoolean("ok")) {
                info.text = getString(R.string.login_error, res.optString("error")); return@launch
            }
            if (!res.optBoolean("found")) {
                info.text = getString(R.string.not_found); return@launch
            }
            showLocated(name, res.getDouble("lat"), res.getDouble("lon"),
                res.getLong("time"), res.optInt("accuracy"))
        }
    }

    private fun showLocated(name: String, lat: Double, lon: Double, time: Long, acc: Int) {
        val p = GeoPoint(lat, lon)
        lastLocated[name] = p
        if (locatedMarker == null) { locatedMarker = Marker(map); map.overlays.add(locatedMarker) }
        locatedMarker!!.position = p
        locatedMarker!!.title = name
        map.controller.animateTo(p)
        map.invalidate()
        info.text = getString(R.string.last_ping_fmt, fmt.format(Date(time * 1000)), acc, lat, lon)
    }

    private fun ring(start: Boolean) {
        val name = selectedTracker() ?: return
        Toast.makeText(this, if (start) getString(R.string.ringing) else getString(R.string.ring_stop), Toast.LENGTH_SHORT).show()
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr(if (start) "play_sound" else "stop_sound", name).toString())
            }
            if (!res.optBoolean("ok"))
                Toast.makeText(this@MainActivity, res.optString("error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun navigate() {
        val name = selectedTracker() ?: return
        val p = lastLocated[name]
        if (p == null) { Toast.makeText(this, getString(R.string.navigate_need_check), Toast.LENGTH_SHORT).show(); return }
        val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${p.latitude},${p.longitude}")
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    private fun doSearch() {
        val q = search.text.toString().trim()
        if (q.isEmpty()) return
        scope.launch {
            val hit = withContext(Dispatchers.IO) {
                try { Geocoder(this@MainActivity, Locale.getDefault()).getFromLocationName(q, 1)?.firstOrNull() }
                catch (e: Exception) { null }
            }
            if (hit != null) {
                map.controller.animateTo(GeoPoint(hit.latitude, hit.longitude))
                map.controller.setZoom(16.0)
            } else {
                Toast.makeText(this@MainActivity, getString(R.string.search_none), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun save() {
        val name = selectedTracker() ?: return
        val arr = JSONArray()
        for (z in workingZones) arr.put(JSONObject().apply {
            put("lat", z[0]); put("lon", z[1]); put("radius_m", z[2])
        })
        prefs.setZones(name, arr)
        prefs.intervalSeconds = intervalMinutes() * 60
        CheckWorker.schedule(this, prefs.intervalSeconds.toLong())
        Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
    }

    private fun bar(onChange: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange()
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { super.onPause(); map.onPause() }
}
