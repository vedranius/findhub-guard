package com.findhubguard

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.SeekBar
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
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

class MainActivity : AppCompatActivity() {

    private lateinit var map: MapView
    private lateinit var spinner: Spinner
    private lateinit var radiusBar: SeekBar
    private lateinit var intervalBar: SeekBar
    private lateinit var radiusLabel: TextView
    private lateinit var intervalLabel: TextView
    private lateinit var prefs: Prefs

    private val scope = CoroutineScope(Dispatchers.Main)
    private var center = GeoPoint(45.8150, 15.9819) // default: Zagreb
    private var radiusM = 500.0
    private var centerMarker: Marker? = null
    private var circle: Polygon? = null
    private var trackerNames = listOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(15.0)
        map.controller.setCenter(center)

        spinner = findViewById(R.id.spinner)
        radiusBar = findViewById(R.id.radius)
        intervalBar = findViewById(R.id.interval)
        radiusLabel = findViewById(R.id.radiusLabel)
        intervalLabel = findViewById(R.id.intervalLabel)

        radiusBar.max = 4950  // 50..5000 m
        radiusBar.progress = (radiusM - 50).toInt()
        intervalBar.max = 345 // 15..360 min
        intervalBar.progress = (prefs.intervalSeconds / 60 - 15).coerceIn(0, 345)
        updateLabels()

        radiusBar.setOnSeekBarChangeListener(simpleBar {
            radiusM = (50 + radiusBar.progress).toDouble(); drawFence(); updateLabels()
        })
        intervalBar.setOnSeekBarChangeListener(simpleBar { updateLabels() })

        findViewById<Button>(R.id.save).setOnClickListener { save() }
        findViewById<Button>(R.id.checkNow).setOnClickListener { checkNow() }

        drawFence()
        loadTrackers()
    }

    private fun intervalMinutes() = 15 + intervalBar.progress

    private fun updateLabels() {
        radiusLabel.text = getString(R.string.radius_fmt, radiusM.toInt())
        intervalLabel.text = getString(R.string.interval_fmt, intervalMinutes())
    }

    private fun drawFence() {
        circle?.let { map.overlays.remove(it) }
        val c = Polygon().apply {
            points = Polygon.pointsAsCircle(center, radiusM)
            fillPaint.color = 0x3300897B
            outlinePaint.color = 0xFF00897B.toInt()
            outlinePaint.strokeWidth = 4f
        }
        circle = c
        map.overlays.add(c)

        if (centerMarker == null) {
            centerMarker = Marker(map).apply {
                isDraggable = true
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                    override fun onMarkerDrag(m: Marker) {
                        center = m.position as GeoPoint; drawFence()
                    }
                    override fun onMarkerDragEnd(m: Marker) { center = m.position as GeoPoint; drawFence() }
                    override fun onMarkerDragStart(m: Marker) {}
                })
            }
            map.overlays.add(centerMarker)
        }
        centerMarker!!.position = center
        map.invalidate()
    }

    private fun loadTrackers() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("list_trackers").toString())
            }
            if (!res.optBoolean("ok")) {
                Toast.makeText(this@MainActivity,
                    getString(R.string.tracker_error, res.optString("error")),
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            val arr = res.getJSONArray("trackers")
            trackerNames = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
            spinner.adapter = ArrayAdapter(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item, trackerNames)
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                    onTrackerSelected(trackerNames[pos])
                }
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            }
            if (trackerNames.isNotEmpty()) onTrackerSelected(trackerNames[0])
        }
    }

    private fun onTrackerSelected(name: String) {
        val fences = prefs.getFences()
        if (fences.has(name)) {
            val f = fences.getJSONObject(name)
            center = GeoPoint(f.getDouble("lat"), f.getDouble("lon"))
            radiusM = f.getDouble("radius_m")
            radiusBar.progress = (radiusM - 50).toInt().coerceIn(0, 4950)
            map.controller.setCenter(center)
        }
        drawFence(); updateLabels()
    }

    private fun selectedTracker(): String? =
        (spinner.selectedItem as? String) ?: trackerNames.firstOrNull()

    private fun save() {
        val name = selectedTracker() ?: return
        prefs.setFence(name, center.latitude, center.longitude, radiusM)
        prefs.intervalSeconds = intervalMinutes() * 60
        CheckWorker.schedule(this, prefs.intervalSeconds.toLong())
        Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
    }

    private fun checkNow() {
        Toast.makeText(this, getString(R.string.checking), Toast.LENGTH_SHORT).show()
        CheckWorker.runOnce(this)
    }

    private fun simpleBar(onChange: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange()
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { super.onPause(); map.onPause() }
}
