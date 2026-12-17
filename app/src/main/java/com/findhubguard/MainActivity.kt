package com.findhubguard

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.location.Geocoder
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.views.overlay.MapEventsOverlay
import java.io.File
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
    private lateinit var info: TextView
    private lateinit var locUpdated: TextView
    private lateinit var locAge: TextView
    private lateinit var lastCheck: TextView
    private lateinit var zoneList: LinearLayout
    private lateinit var liveBtn: Button
    private lateinit var checkBtn: Button
    private lateinit var prefs: Prefs

    private val scope = CoroutineScope(Dispatchers.Main)
    private var radiusM = 200.0
    private var trackerNames = listOf<String>()
    private var workingZones = JSONArray()
    private val zoneOverlays = mutableListOf<Polygon>()
    private var locatedMarker: Marker? = null
    private var trail: Polyline? = null
    private val lastLocated = HashMap<String, GeoPoint>()
    private var liveOn = false
    private var drawMode = false
    private val drawPts = mutableListOf<GeoPoint>()
    private var drawLine: Polyline? = null
    private val fmtFull = SimpleDateFormat("dd.MM.yyyy. HH:mm:ss", Locale.getDefault())
    private val lastTime = HashMap<String, Long>()
    private val lastAcc = HashMap<String, Int>()
    private var statusJob: Job? = null
    private var checking = false

    private fun db() = File(filesDir, "findhub_guard.db").absolutePath

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 31) {
            perms.add(android.Manifest.permission.BLUETOOTH_SCAN)
            perms.add(android.Manifest.permission.BLUETOOTH_CONNECT)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 1)

        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(15.0)
        map.controller.setCenter(GeoPoint(45.8150, 15.9819))

        // Tap handler used for finger-drawing a polygon zone.
        val tapReceiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                if (drawMode) { addDrawVertex(p); return true }
                return false
            }
            override fun longPressHelper(p: GeoPoint): Boolean = false
        }
        map.overlays.add(0, MapEventsOverlay(tapReceiver))

        spinner = findViewById(R.id.spinner)
        search = findViewById(R.id.search)
        radiusBar = findViewById(R.id.radius)
        intervalBar = findViewById(R.id.interval)
        radiusLabel = findViewById(R.id.radiusLabel)
        intervalLabel = findViewById(R.id.intervalLabel)
        info = findViewById(R.id.info)
        locUpdated = findViewById(R.id.locUpdated)
        locAge = findViewById(R.id.locAge)
        lastCheck = findViewById(R.id.lastCheck)
        zoneList = findViewById(R.id.zoneList)
        liveBtn = findViewById(R.id.live)

        radiusBar.max = 4950
        radiusBar.progress = (radiusM - 50).toInt()
        intervalBar.max = 359
        intervalBar.progress = (prefs.intervalSeconds / 60 - 1).coerceIn(0, 359)
        updateLabels()
        radiusBar.setOnSeekBarChangeListener(bar { radiusM = (50 + radiusBar.progress).toDouble(); updateLabels() })
        intervalBar.setOnSeekBarChangeListener(bar { updateLabels() })

        findViewById<Button>(R.id.btnSearch).setOnClickListener { doSearch() }
        findViewById<Button>(R.id.addZone).setOnClickListener {
            if (drawMode) finishDrawZone() else showAddZoneDialog()
        }
        findViewById<Button>(R.id.addZone).setOnLongClickListener {
            if (drawMode) { cancelDrawZone(); true } else false
        }
        checkBtn = findViewById(R.id.checkNow)
        checkBtn.setOnClickListener { checkNow() }
        findViewById<Button>(R.id.ring).setOnClickListener { ring(true) }
        findViewById<Button>(R.id.ring).setOnLongClickListener { ring(false); true }
        findViewById<Button>(R.id.navigate).setOnClickListener { navigate() }
        findViewById<Button>(R.id.soundFind).setOnClickListener {
            val n = selectedTracker()
            if (n == null) { Toast.makeText(this, getString(R.string.no_trackers), Toast.LENGTH_SHORT).show() }
            else startActivity(Intent(this, SoundFinderActivity::class.java).putExtra("name", n))
        }
        findViewById<Button>(R.id.save).setOnClickListener { save() }
        findViewById<Button>(R.id.settings).setOnClickListener { openSettings() }
        findViewById<Button>(R.id.log).setOnClickListener {
            startActivity(Intent(this, LogActivity::class.java))
        }
        findViewById<Button>(R.id.timeline).setOnClickListener {
            startActivity(Intent(this, TimelineActivity::class.java).putExtra("name", selectedTracker()))
        }
        liveBtn.setOnClickListener { toggleLive() }
        findViewById<Button>(R.id.monitor).setOnClickListener { toggleMonitor() }
        if (prefs.monitoring) MonitorService.start(this)
        updateMonitorLabel()
        val ver = findViewById<TextView>(R.id.version)
        ver.text = getString(R.string.version_update_fmt, BuildConfig.VERSION_NAME)
        ver.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/vedranius/findhub-guard/releases/latest")))
        }
        findViewById<Button>(R.id.lang).setOnClickListener { pickLanguage() }
        findViewById<Button>(R.id.help).setOnClickListener {
            startActivity(Intent(this, HelpActivity::class.java))
        }
        findViewById<Button>(R.id.account).setOnClickListener {
            startActivity(Intent(this, AccountActivity::class.java))
        }
        findViewById<Button>(R.id.pawBtn).setOnClickListener {
            startActivity(Intent(this, PawToPawActivity::class.java))
        }
        findViewById<Button>(R.id.findHubBtn).setOnClickListener { openFindHub() }
        renderLocation(null)
        renderLastCheck(prefs.lastCheckTs)

        loadTrackers()
    }

    private fun intervalMinutes() = 1 + intervalBar.progress
    private fun updateLabels() {
        radiusLabel.text = getString(R.string.radius_fmt, radiusM.toInt())
        intervalLabel.text = getString(R.string.interval_fmt, intervalMinutes())
    }

    // ---------------------------------------------------------------- zones
    private fun zoneColor(kind: String) =
        if (kind == "nogo") 0xFFD32F2F.toInt() else 0xFF00897B.toInt()

    private fun haversineM(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(la1); val p2 = Math.toRadians(la2)
        val dp = Math.toRadians(la2 - la1); val dl = Math.toRadians(lo2 - lo1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) +
                Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)))
    }

    private fun drawZones() {
        zoneOverlays.forEach { map.overlays.remove(it) }
        zoneOverlays.clear()
        for (i in 0 until workingZones.length()) {
            val z = workingZones.getJSONObject(i)
            val col = zoneColor(z.optString("kind", "safe"))
            val poly = z.optJSONArray("poly")
            val c = Polygon().apply {
                points = if (poly != null && poly.length() >= 3) {
                    (0 until poly.length()).map {
                        val pt = poly.getJSONArray(it)
                        GeoPoint(pt.getDouble(0), pt.getDouble(1))
                    }
                } else {
                    Polygon.pointsAsCircle(
                        GeoPoint(z.getDouble("lat"), z.getDouble("lon")), z.getDouble("radius_m"))
                }
                fillPaint.color = (0x33000000.toInt()) or (col and 0x00FFFFFF)
                outlinePaint.color = col
                outlinePaint.strokeWidth = 4f
            }
            zoneOverlays.add(c); map.overlays.add(c)
        }
        map.invalidate()
    }

    private fun startDrawZone() {
        drawMode = true
        drawPts.clear()
        drawLine?.let { map.overlays.remove(it); drawLine = null }
        findViewById<Button>(R.id.addZone).text = getString(R.string.draw_finish_fmt, 0)
        info.text = getString(R.string.draw_hint)
        Toast.makeText(this, getString(R.string.draw_hint), Toast.LENGTH_LONG).show()
    }

    private fun addDrawVertex(p: GeoPoint) {
        drawPts.add(p)
        drawLine?.let { map.overlays.remove(it) }
        val pl = Polyline().apply {
            setPoints(if (drawPts.size >= 3) drawPts + drawPts.first() else drawPts.toList())
            outlinePaint.color = 0xFF00897B.toInt(); outlinePaint.strokeWidth = 5f
        }
        drawLine = pl; map.overlays.add(pl)
        findViewById<Button>(R.id.addZone).text = getString(R.string.draw_finish_fmt, drawPts.size)
        map.invalidate()
    }

    private fun finishDrawZone() {
        if (drawPts.size < 3) {
            Toast.makeText(this, getString(R.string.draw_need3), Toast.LENGTH_SHORT).show(); return
        }
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 0) }
        val labelEt = EditText(this).apply { hint = getString(R.string.zone_label_hint) }
        val kindSp = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf(getString(R.string.zone_safe), getString(R.string.zone_nogo)))
        }
        v.addView(labelEt); v.addView(kindSp)
        AlertDialog.Builder(this).setTitle(R.string.add_zone_title_poly).setView(v)
            .setPositiveButton(R.string.add) { _, _ ->
                val poly = JSONArray()
                for (gp in drawPts) poly.put(JSONArray().put(gp.latitude).put(gp.longitude))
                val z = JSONObject().apply {
                    put("label", labelEt.text.toString().ifEmpty { getString(R.string.zone_default) })
                    put("kind", if (kindSp.selectedItemPosition == 1) "nogo" else "safe")
                    put("poly", poly)
                }
                workingZones.put(z)
                exitDrawMode(); drawZones(); refreshZoneList()
                Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun cancelDrawZone() {
        exitDrawMode(); Toast.makeText(this, getString(R.string.cancel), Toast.LENGTH_SHORT).show()
    }

    private fun exitDrawMode() {
        drawMode = false
        drawPts.clear()
        drawLine?.let { map.overlays.remove(it); drawLine = null }
        findViewById<Button>(R.id.addZone).text = getString(R.string.add_zone)
        map.invalidate()
    }

    private fun refreshZoneList() {
        zoneList.removeAllViews()
        for (i in 0 until workingZones.length()) {
            val z = workingZones.getJSONObject(i)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val label = z.optString("label", "Zona")
            val kind = if (z.optString("kind") == "nogo") "NO-GO" else "safe"
            val isPoly = z.has("poly")
            val sizeStr = if (isPoly) {
                val pts = z.optJSONArray("poly")
                getString(R.string.zone_poly_fmt, pts?.length() ?: 0)
            } else {
                "${z.optDouble("radius_m", 200.0).toInt()} m"
            }
            val tv = TextView(this).apply {
                text = "• $label  ($kind, $sizeStr)"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val del = Button(this).apply {
                text = "✕"
                setOnClickListener { removeZone(i) }
            }
            row.addView(tv); row.addView(del)
            zoneList.addView(row)
        }
    }

    private fun showAddZoneDialog() {
        val items = arrayOf(
            getString(R.string.zone_circle),   // "Kružna zona (radijus)"
            getString(R.string.zone_polygon)   // "Poligon (crtanje)"
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.add_zone))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> addZoneDialog()       // circle
                    1 -> startDrawZone()       // polygon
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun addZoneDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 0)
        }
        val label = EditText(this).apply { hint = getString(R.string.zone_label_hint) }
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val safe = RadioButton(this).apply { text = getString(R.string.zone_safe); id = 1 }
        val nogo = RadioButton(this).apply { text = getString(R.string.zone_nogo); id = 2 }
        group.addView(safe); group.addView(nogo); group.check(1)
        container.addView(label); container.addView(group)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.add_zone_title, radiusM.toInt()))
            .setView(container)
            .setPositiveButton(getString(R.string.add)) { _, _ ->
                val c = map.mapCenter
                val isNogo = group.checkedRadioButtonId == 2
                val z = JSONObject().apply {
                    put("lat", c.latitude); put("lon", c.longitude); put("radius_m", radiusM)
                    put("label", label.text.toString().ifBlank { getString(R.string.zone_default) })
                    put("kind", if (isNogo) "nogo" else "safe")
                    put("alert_enter", if (isNogo) true else true)
                    put("alert_exit", if (isNogo) false else true)
                }
                workingZones.put(z); drawZones(); refreshZoneList()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun removeZone(index: Int) {
        val n = JSONArray()
        for (i in 0 until workingZones.length()) if (i != index) n.put(workingZones.getJSONObject(i))
        workingZones = n; drawZones(); refreshZoneList()
    }

    // ------------------------------------------------------------- trackers
    private fun loadTrackers() {
        loadStoredLocations()
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                try { JSONObject(App.py().callAttr("list_trackers").toString()) }
                catch (e: Exception) { JSONObject().put("ok", false).put("error", e.toString()) }
            }
            if (!res.optBoolean("ok")) {
                val err = res.optString("error")
                lastCheck.text = getString(R.string.check_error_fmt, err)
                Toast.makeText(this@MainActivity, getString(R.string.tracker_error, err), Toast.LENGTH_LONG).show()
                return@launch
            }
            val arr = res.getJSONArray("trackers")
            trackerNames = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
            spinner.adapter = object : ArrayAdapter<String>(this@MainActivity,
                R.layout.item_tracker_spinner, R.id.trackerName, trackerNames) {
                override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                    val view = convertView ?: layoutInflater.inflate(R.layout.item_tracker_spinner, parent, false)
                    view.findViewById<TextView>(R.id.trackerName).text = trackerNames[pos]
                    val iconRef = prefs.getIcon(trackerNames[pos])
                    view.findViewById<ImageView>(R.id.trackerIcon).setImageDrawable(
                        TrackerIconHelper.loadIcon(this@MainActivity, iconRef))
                    return view
                }
                override fun getDropDownView(pos: Int, convertView: View?, parent: ViewGroup): View {
                    val view = convertView ?: layoutInflater.inflate(R.layout.item_tracker_spinner, parent, false)
                    view.findViewById<TextView>(R.id.trackerName).text = trackerNames[pos]
                    val iconRef = prefs.getIcon(trackerNames[pos])
                    view.findViewById<ImageView>(R.id.trackerIcon).setImageDrawable(
                        TrackerIconHelper.loadIcon(this@MainActivity, iconRef))
                    return view
                }
            }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                    onTrackerSelected(trackerNames[pos])
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
            if (trackerNames.isNotEmpty()) onTrackerSelected(trackerNames[0])
        }
    }

    private fun onTrackerSelected(name: String) {
        workingZones = prefs.getZones(name)
        drawZones(); refreshZoneList()
        locatedMarker?.let { map.overlays.remove(it); locatedMarker = null }
        trail?.let { map.overlays.remove(it); trail = null }
        renderLocation(name)
        updateMarker(name, false)
        if (workingZones.length() > 0) {
            /* center on first zone */
            val z = workingZones.getJSONObject(0)
            if (z.has("lat") && z.has("lon")) {
                map.controller.setCenter(GeoPoint(z.getDouble("lat"), z.getDouble("lon")))
            } else {
                val poly = z.optJSONArray("poly")
                if (poly != null && poly.length() >= 3) {
                    val first = poly.getJSONArray(0)
                    map.controller.setCenter(GeoPoint(first.getDouble(0), first.getDouble(1)))
                }
            }
        }
        drawTrail(name)
    }

    private fun selectedTracker(): String? =
        (spinner.selectedItem as? String) ?: trackerNames.firstOrNull()

    // --------------------------------------------------------------- locate
    /* Provjera radi u pozadini i ne prepisuje prikaz lokacije nikakvim "tražim/pokušavam" tekstom.
       Prikaz uvijek ostaje: stvarna zadnja lokacija + točno vrijeme kad ju je Google zadnji put ažurirao. */
    private fun checkNow() {
        val name = selectedTracker() ?: return
        if (checking) return
        checking = true
        checkBtn.isEnabled = false
        // Lokacija i njeno točno vrijeme ostaju vidljivi; samo red "Zadnja provjera" pokaže da upit traje.
        lastCheck.text = getString(R.string.check_running_fmt)
        scope.launch {
            try {
                val phone = withContext(Dispatchers.IO) { Loc.last(this@MainActivity) }
                val extra = if (prefs.pawLinked) prefs.pawSelected else emptySet<String>()
                val cfg = prefs.buildCheckConfig(db(), phone?.first, phone?.second, name, name, extraNames = extra)
                val res = withContext(Dispatchers.IO) {
                    JSONObject(App.py().callAttr("run_check", cfg.toString()).toString())
                }
                if (!res.optBoolean("ok")) {
                    val err = res.optString("error")
                    if (err.isNotEmpty()) {
                        val msg = getString(R.string.check_error_fmt, err)
                        lastCheck.text = msg
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                    renderLocation(name)
                    return@launch
                }
                res.optJSONArray("events")?.let { evs ->
                    for (i in 0 until evs.length())
                        Notifications.notifyEvent(this@MainActivity, evs.getJSONObject(i), prefs)
                }
                val lo = res.optJSONObject("locations")?.optJSONObject(name)
                val st = res.optJSONObject("status")?.optJSONObject(name)
                val ts = System.currentTimeMillis() / 1000
                val checkTime = fmtFull.format(Date(ts * 1000))
                if (lo != null) {
                    val t = lo.optLong("time")
                    val lat = lo.optDouble("lat")
                    val lon = lo.optDouble("lon")
                    val acc = lo.optInt("accuracy")
                    val stale = lo.optBoolean("stale", false)
                    if (t > 0 && lat.isFinite() && lon.isFinite()) {
                        showLocated(name, lat, lon, t, acc, !stale)
                    }
                    prefs.lastCheckTs = ts
                    lastCheck.text = if (stale)
                        getString(R.string.last_check_cached_fmt, checkTime)
                    else getString(R.string.last_check_fmt, checkTime)
                } else {
                    prefs.lastCheckTs = ts
                    val reason = st?.optString("reason") ?: ""
                    val err = st?.optString("error") ?: ""
                    val msg = when (reason) {
                        "list_error" -> getString(R.string.check_list_error_fmt, err.ifEmpty { "-" })
                        "no_tag" -> getString(R.string.check_no_tag)
                        "locate_error" -> getString(R.string.check_locate_error_fmt, err.ifEmpty { "-" })
                        "no_report" -> getString(R.string.check_no_report)
                        "no_coords" -> getString(R.string.check_no_coords)
                        else -> getString(R.string.check_no_location)
                    }
                    lastCheck.text = getString(R.string.last_check_fmt, checkTime) + " · " + msg
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                }
                renderLocation(name, showDistance = true)
                if (prefs.pawLinked) {
                    withContext(Dispatchers.IO) {
                        try { Bridge.pushLocations(applicationContext, res.optJSONObject("locations")) } catch (_: Exception) {}
                    }
                }
                drawTrail(name)
            } catch (e: Exception) {
                CrashLog.note(this@MainActivity, "checkNow", e.toString())
                lastCheck.text = getString(R.string.check_error_fmt, e.localizedMessage ?: e.toString())
                Toast.makeText(this@MainActivity, getString(R.string.check_error_fmt, e.localizedMessage ?: e.toString()), Toast.LENGTH_LONG).show()
            } finally {
                checking = false
                checkBtn.isEnabled = true
                renderLocation(selectedTracker())
            }
        }
    }

    private fun pickLanguage() {
        val tags = arrayOf("hr", "en")
        val names = arrayOf("Hrvatski", "English")
        AlertDialog.Builder(this).setTitle(getString(R.string.lang_title))
            .setItems(names) { _, i ->
                prefs.language = tags[i]
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags[i]))
            }.show()
    }

    private fun showLocated(name: String, lat: Double, lon: Double, time: Long, acc: Int, animate: Boolean) {
        if (isFinishing || isDestroyed) return
        lastLocated[name] = GeoPoint(lat, lon)
        lastTime[name] = time
        lastAcc[name] = acc
        updateMarker(name, animate)
        renderLocation(name)
    }

    private fun updateMarker(name: String, animate: Boolean) {
        val p = lastLocated[name] ?: return
        try {
            if (locatedMarker == null) {
                if (map.repository == null) return   // map not fully initialised yet
                locatedMarker = Marker(map); map.overlays.add(locatedMarker)
            }
            locatedMarker!!.position = p
            locatedMarker!!.title = name
            if (animate) map.controller.animateTo(p)
            map.invalidate()
        } catch (e: Exception) {
            CrashLog.note(this, "showLocated", e.toString())
        }
    }

    private fun relativeAge(timeSec: Long): String {
        val diff = (System.currentTimeMillis() / 1000 - timeSec).coerceAtLeast(0)
        return when {
            diff < 60 -> getString(R.string.age_now)
            diff < 3600 -> getString(R.string.age_min_fmt, (diff / 60).toInt())
            diff < 86400 -> getString(R.string.age_hm_fmt, (diff / 3600).toInt(), ((diff % 3600) / 60).toInt())
            else -> getString(R.string.age_dhm_fmt, (diff / 86400).toInt(), ((diff % 86400) / 3600).toInt())
        }
    }

    private fun renderLocation(name: String?, showDistance: Boolean = false) {
        val n = name ?: selectedTracker()
        val p = if (n != null) lastLocated[n] else null
        val t = if (n != null) lastTime[n] else null
        if (n != null && p != null && t != null && t > 0) {
            locUpdated.text = getString(R.string.loc_updated_fmt, fmtFull.format(Date(t * 1000)))
            locAge.text = relativeAge(t)
            val acc = lastAcc[n] ?: 0
            var line = getString(R.string.coord_fmt, p.latitude, p.longitude, acc)
            if (showDistance) {
                val phone = Loc.last(this)
                if (phone != null) {
                    val d = haversineM(phone.first, phone.second, p.latitude, p.longitude)
                    val ds = if (d >= 1000) String.format(Locale.US, "%.1f km", d / 1000.0)
                             else String.format(Locale.US, "%.0f m", d)
                    line += getString(R.string.distance_fmt, ds)
                }
            }
            info.text = line
        } else {
            locUpdated.text = getString(R.string.loc_none_title)
            locAge.text = getString(R.string.loc_none_sub)
            info.text = ""
        }
    }

    private fun renderLastCheck(ts: Long) {
        lastCheck.text = if (ts > 0) getString(R.string.last_check_fmt, fmtFull.format(Date(ts * 1000))) else ""
    }

    private fun loadStoredLocations() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try { JSONObject(App.py().callAttr("overview", db()).toString()) }
                catch (e: Exception) { JSONObject().put("ok", false) }
            }
            if (loaded.optBoolean("ok")) {
                val arr = loaded.optJSONArray("trackers") ?: null
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        val n = t.optString("name")
                        if (n.isEmpty() || t.isNull("last_lat") || t.isNull("last_lon")) continue
                        val lat = t.optDouble("last_lat"); val lon = t.optDouble("last_lon")
                        val tm = t.optLong("last_time")
                        if (lat.isFinite() && lon.isFinite() && tm > 0) {
                            lastLocated[n] = GeoPoint(lat, lon)
                            lastTime[n] = tm
                            lastAcc[n] = t.optDouble("last_accuracy", 0.0).toInt()
                        }
                    }
                }
            }
            val cur = selectedTracker()
            if (cur != null) {
                updateMarker(cur, false)
                renderLocation(cur, showDistance = true)
            } else renderLocation(null)
            renderLastCheck(prefs.lastCheckTs)
            updatePawLabel()
        }
    }

    private fun updatePawLabel() {
        val b = findViewById<Button>(R.id.pawBtn)
        b.text = getString(if (prefs.pawLinked) R.string.paw_btn_linked else R.string.paw_btn)
    }

    private fun startStatusUpdates() {
        statusJob?.cancel()
        statusJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                tick++
                val cur = selectedTracker()
                val t = if (cur != null) lastTime[cur] else null
                if (cur != null && t != null && t > 0) locAge.text = relativeAge(t)
                renderLastCheck(prefs.lastCheckTs)
                if (tick % 15 == 0) {
                    // tiho osvježi lokaciju iz lokalne baze (pozadinski servis je upisuje)
                    loadStoredLocations()
                }
            }
        }
    }

    private fun drawTrail(name: String) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("history", db(), name, 30).toString())
            }
            if (!res.optBoolean("ok")) return@launch
            val arr = res.optJSONArray("events") ?: return@launch
            val pts = ArrayList<GeoPoint>()
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                if (e.optString("type") == "ping" && !e.isNull("lat"))
                    pts.add(GeoPoint(e.getDouble("lat"), e.getDouble("lon")))
            }
            trail?.let { map.overlays.remove(it) }
            if (pts.size >= 2) {
                val pl = Polyline().apply { setPoints(pts); outlinePaint.strokeWidth = 5f
                    outlinePaint.color = 0xFF3949AB.toInt() }
                trail = pl; map.overlays.add(pl); map.invalidate()
            }
        }
    }

    // ----------------------------------------------------------------- live
    private fun toggleLive() {
        liveOn = !liveOn
        liveBtn.text = getString(if (liveOn) R.string.live_on else R.string.live_off)
        if (liveOn) scope.launch {
            while (liveOn) {
                checkNow()
                delay(45_000)
            }
        }
    }

    private fun toggleMonitor() {
        if (prefs.monitoring) {
            startService(android.content.Intent(this, MonitorService::class.java).setAction(MonitorService.ACTION_STOP))
            prefs.monitoring = false
        } else {
            MonitorService.start(this)
        }
        updateMonitorLabel()
    }

    private fun updateMonitorLabel() {
        findViewById<Button>(R.id.monitor).text =
            getString(if (prefs.monitoring) R.string.monitor_on else R.string.monitor_off)
    }

    // ----------------------------------------------------------------- misc
    private fun ring(start: Boolean) {
        val name = selectedTracker() ?: return
        Toast.makeText(this, if (start) getString(R.string.ringing) else getString(R.string.ring_stop), Toast.LENGTH_SHORT).show()
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr(if (start) "play_sound" else "stop_sound", name).toString())
            }
            if (!res.optBoolean("ok")) Toast.makeText(this@MainActivity, res.optString("error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun navigate() {
        val name = selectedTracker() ?: return
        val p = lastLocated[name] ?: run {
            Toast.makeText(this, getString(R.string.navigate_need_check), Toast.LENGTH_SHORT).show(); return
        }
        startActivity(Intent(Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${p.latitude},${p.longitude}")))
    }

    private fun openSettings() {
        val name = selectedTracker() ?: return
        startActivity(Intent(this, TrackerSettingsActivity::class.java).putExtra("name", name))
    }

    /** Otvori Google Find Hub aplikaciju na istom racunu (ili web Find Hub ako aplikacija nije instalirana). */
    private fun openFindHub() {
        val pkg = "com.google.android.apps.adm"
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            try { launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(launch); return } catch (_: Exception) {}
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/android/find")).setPackage(pkg))
            return
        } catch (_: Exception) {}
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/android/find")))
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.open_findhub_error), Toast.LENGTH_SHORT).show()
        }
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
                map.controller.animateTo(GeoPoint(hit.latitude, hit.longitude)); map.controller.setZoom(16.0)
            } else Toast.makeText(this@MainActivity, getString(R.string.search_none), Toast.LENGTH_SHORT).show()
        }
    }

    private fun save() {
        val name = selectedTracker() ?: return
        prefs.setZones(name, workingZones)
        prefs.intervalSeconds = intervalMinutes() * 60
        MonitorService.start(this)
        updateMonitorLabel()
        Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
    }

    private fun bar(onChange: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange()
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    override fun onResume() {
        super.onResume(); map.onResume(); updateMonitorLabel()
        updatePawLabel()
        loadStoredLocations()
        startStatusUpdates()
        if (prefs.pawLinked) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    try { Bridge.ensureFresh(applicationContext); Bridge.flush(applicationContext) } catch (_: Exception) {}
                }
                updatePawLabel()
            }
        }
        startBleScanning()
    }
    override fun onPause() {
        super.onPause(); map.onPause(); liveOn = false
        liveBtn.text = getString(R.string.live_off)
        statusJob?.cancel(); statusJob = null
        BleScanner.stop()
    }

    private fun startBleScanning() {
        BleScanner.start(this) { rssi, devName ->
            if (rssi > -100) {
                val pct = BleScanner.rssiToPercent(rssi)
                val dist = BleScanner.rssiToDistance(rssi)
                info.text = getString(R.string.ble_proximity_fmt, pct, dist, rssi)
            }
        }
    }
}
