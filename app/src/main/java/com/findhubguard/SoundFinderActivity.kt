package com.findhubguard

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Find by sound v4:
 *  1. Records a beep sample → stores as FloatArray
 *  2. During search, uses sliding-window energy in 2–5 kHz band
 *  3. If sample exists, also runs cross-correlation for better selectivity
 */
class SoundFinderActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    private lateinit var meter: CircularProgressIndicator
    private lateinit var levelText: TextView
    private lateinit var stateText: TextView
    private lateinit var distText: TextView

    private var name: String? = null
    @Volatile private var recording = false
    private var audioThread: Thread? = null
    private var rollingMax = 200.0
    private var shownLevel = 0.0

    // ---- bandpass: 2nd-order Butterworth, fc=3000, BW=3000 (1.5k–4.5k), fs=16000 ----
    // Pre-calculated using standard BPF design
    private var bpB0 = 0.0; private var bpB1 = 0.0; private var bpB2 = 0.0
    private var bpA1 = 0.0; private var bpA2 = 0.0
    private var bpZ1 = 0.0; private var bpZ2 = 0.0

    // ---- sample data ----
    private var sampleData: FloatArray? = null

    companion object {
        private const val SAMPLE_FILE = "tracker_sample_v5.dat"
        private const val CORRWindowSize = 8000  // 500ms @ 16 kHz
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sound_finder)

        meter = findViewById(R.id.meter)
        levelText = findViewById(R.id.level)
        stateText = findViewById(R.id.state)
        distText = findViewById(R.id.distText)
        name = intent.getStringExtra("name")
        val iconRef = Prefs(this).getIcon(name ?: "")
        findViewById<ImageView>(R.id.trackerIcon).setImageDrawable(
            TrackerIconHelper.loadIcon(this, iconRef))
        findViewById<TextView>(R.id.trackerName).text = name ?: ""

        findViewById<Button>(R.id.ringAgain).setOnClickListener { ringStart() }
        findViewById<Button>(R.id.stopClose).setOnClickListener { ringStop(); finish() }
        findViewById<Button>(R.id.recordSample).setOnClickListener { recordSampleDialog() }

        loadSample()
        updateSampleStatus()
        initBandpass(1500.0, 1000.0, 16000.0)
        ringStart()
        ensureMicThenListen()
        showDistance()
    }

    // ---- bandpass filter design (2nd order Butterworth BPF) ----
    private fun initBandpass(fc: Double, bw: Double, fs: Double) {
        val w0 = 2.0 * Math.PI * fc / fs
        val cosW = Math.cos(w0)
        // sinh(x) = (e^x - e^-x) / 2
        val ln2over2 = Math.log(2.0) / 2.0
        val arg = ln2over2 * bw / fc * w0 / Math.sin(w0)
        val alpha = Math.sin(w0) * (Math.exp(arg) - Math.exp(-arg)) / 2.0
        val a0 = 1.0 + alpha
        bpB0 = alpha / a0; bpB1 = 0.0; bpB2 = -alpha / a0
        bpA1 = -2.0 * cosW / a0; bpA2 = (1.0 - alpha) / a0
        bpZ1 = 0.0; bpZ2 = 0.0
    }

    private fun filterSample(input: Double): Double {
        val y = bpB0 * input + bpZ1
        bpZ1 = bpB1 * input - bpA1 * y + bpZ2
        bpZ2 = bpB2 * input - bpA2 * y
        return y
    }

    // ---- sample recording ----
    private fun sampleFile(): File = File(filesDir, SAMPLE_FILE)

    private fun loadSample() {
        try {
            val f = sampleFile()
            if (!f.exists()) { sampleData = null; return }
            ObjectInputStream(f.inputStream()).use { sampleData = it.readObject() as? FloatArray }
        } catch (_: Exception) { sampleData = null }
    }

    private fun saveSample(data: FloatArray) {
        try {
            ObjectOutputStream(FileOutputStream(sampleFile())).use { it.writeObject(data) }
            sampleData = data
        } catch (_: Exception) { sampleData = null }
    }

    private fun updateSampleStatus() {
        val has = sampleData != null
        findViewById<Button>(R.id.recordSample).text = getString(
            if (has) R.string.snd_sample_status_ok else R.string.snd_record_btn)
    }

    private fun recordSampleDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.snd_record_title))
            .setMessage(getString(R.string.snd_record_msg))
            .setPositiveButton(getString(R.string.snd_record_start)) { _, _ -> startRecordingSample() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    @Volatile private var recordingSample = false

    private fun startRecordingSample() {
        if (recordingSample) return
        recordingSample = true
        stateText.text = getString(R.string.snd_recording)
        ringStart()

        Thread {
            Thread.sleep(2000)  // wait for beep to stabilize
            val sr = 16000
            val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val bufSize = max(minBuf, 8192)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufSize * 2)
            } catch (_: Exception) { recordingSample = false; return@Thread }

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                try { rec.release() } catch (_: Exception) {}
                recordingSample = false; return@Thread
            }

            val capture = ArrayList<Short>()
            val buf = ShortArray(bufSize)
            try {
                rec.startRecording()
                val deadline = System.currentTimeMillis() + 6000
                while (recordingSample && System.currentTimeMillis() < deadline) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) for (i in 0 until read) capture.add(buf[i])
                }
            } catch (_: Exception) {} finally {
                try { rec.stop() } catch (_: Exception) {}
                try { rec.release() } catch (_: Exception) {}
            }

            recordingSample = false
            if (capture.size < 3200) {
                main.post { stateText.text = getString(R.string.snd_sample_failed) }
                ringStop(); return@Thread
            }

            // Convert to float
            val floatArr = FloatArray(capture.size) { capture[it].toFloat() / 32768f }

            // Apply bandpass filter to isolate the beep frequencies
            val bpFilter = doubleArrayOf(0.0, 0.0) // temp state
            val filtered = FloatArray(floatArr.size)
            var z1 = 0.0; var z2 = 0.0
            for (i in floatArr.indices) {
                val y = bpB0 * floatArr[i] + z1
                z1 = bpB1 * floatArr[i] - bpA1 * y + z2
                z2 = bpB2 * floatArr[i] - bpA2 * y
                filtered[i] = y.toFloat()
            }

            // Find the loudest 500ms segment (the beep) using filtered signal
            val segLen = CORRWindowSize
            var bestEnergy = 0.0; var bestIdx = 0
            for (i in 0..filtered.size - segLen step segLen / 5) {
                var e = 0.0
                for (j in i until i + segLen) e += filtered[j] * filtered[j]
                if (e > bestEnergy) { bestEnergy = e; bestIdx = i }
            }
            val beep = filtered.copyOfRange(bestIdx, min(bestIdx + segLen, filtered.size))
            // Normalise to peak ±1
            val peak = beep.maxOfOrNull { abs(it) } ?: 1f
            val norm = FloatArray(beep.size) { beep[it] / max(peak, 0.01f) }

            saveSample(norm)
            main.post {
                stateText.text = getString(R.string.snd_sample_saved)
                updateSampleStatus()
            }
            ringStop()
        }.start()
    }

    // ---- distance display ----
    private fun showDistance() {
        val n = name ?: return
        scope.launch {
            val db = withContext(Dispatchers.IO) { File(filesDir, "findhub_guard.db").absolutePath }
            val phone = withContext(Dispatchers.IO) { Loc.last(this@SoundFinderActivity) }
            if (phone == null) { distText.text = getString(R.string.snd_dist_no_phone); return@launch }
            try {
                val res = withContext(Dispatchers.IO) {
                    JSONObject(App.py().callAttr("history", db, n, 1).toString())
                }
                val arr = res.optJSONArray("events")
                if (arr == null || arr.length() == 0) { distText.text = getString(R.string.snd_dist_no_location); return@launch }
                val last = arr.getJSONObject(arr.length() - 1)
                val d = haversineM(phone.first, phone.second, last.getDouble("lat"), last.getDouble("lon"))
                val ds = if (d >= 1000) String.format("%.1f km", d / 1000.0) else String.format("%.0f m", d)
                distText.text = getString(R.string.snd_dist_fmt, ds)
            } catch (_: Exception) { distText.text = getString(R.string.snd_dist_no_location) }
        }
    }

    private fun haversineM(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(la1); val p2 = Math.toRadians(la2)
        val dp = Math.toRadians(la2 - la1); val dl = Math.toRadians(lo2 - lo1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * Math.asin(min(1.0, sqrt(a)))
    }

    // ---- mic + audio processing ----
    private fun ensureMicThenListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            startListening()
        else ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 71)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 71 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startListening()
        else stateText.text = getString(R.string.snd_no_mic)
    }

    private fun ringStart() {
        val n = name ?: return
        stateText.text = getString(R.string.snd_finding)
        scope.launch { withContext(Dispatchers.IO) { try { App.py().callAttr("play_sound", n) } catch (_: Exception) {} } }
    }

    private fun ringStop() {
        val n = name ?: return
        scope.launch { withContext(Dispatchers.IO) { try { App.py().callAttr("stop_sound", n) } catch (_: Exception) {} } }
    }

    private fun startListening() {
        if (recording) return
        recording = true
        initBandpass(1500.0, 1000.0, 16000.0)

        audioThread = Thread {
            val sr = 16000
            val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val bufSize = max(minBuf, 4096)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufSize * 2)
            } catch (e: Exception) { main.post { stateText.text = getString(R.string.snd_no_mic) }; recording = false; return@Thread }

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                main.post { stateText.text = getString(R.string.snd_no_mic) }
                try { rec.release() } catch (_: Exception) {}
                recording = false; return@Thread
            }

            // Rolling window for cross-correlation
            val corrWindow = FloatArray(CORRWindowSize)
            var corrPos = 0; var corrFull = false
            // Envelope buffer (smoothed energy)
            var envelope = 0.0
            // AGC: running RMS for automatic gain control
            var agcRms = 0.001
            val AGC_TARGET = 0.15
            val AGC_ATTACK = 0.05
            val AGC_DECAY = 0.005

            val buf = ShortArray(bufSize)
            try {
                rec.startRecording()
                while (recording) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read <= 1) continue

                    var sumFiltered = 0.0
                    var sumRaw = 0.0
                    for (i in 0 until read) {
                        val s = buf[i].toDouble() / 32768.0
                        sumRaw += s * s

                        // Update running RMS for AGC (per-sample exponential)
                        val absS = abs(s)
                        if (absS > agcRms) agcRms += AGC_ATTACK * (absS - agcRms)
                        else agcRms += AGC_DECAY * (absS - agcRms)
                        if (agcRms < 0.0001) agcRms = 0.0001

                        // Apply AGC: normalize to target level
                        val gain = (AGC_TARGET / agcRms).coerceIn(0.5, 50.0)
                        val gained = (s * gain).coerceIn(-1.0, 1.0)

                        val filtered = filterSample(gained)
                        sumFiltered += filtered * filtered

                        corrWindow[corrPos] = filtered.toFloat()
                        corrPos = (corrPos + 1) % corrWindow.size
                        if (corrPos == 0) corrFull = true
                    }

                    val rmsFiltered = sqrt(sumFiltered / read)
                    val rmsRaw = sqrt(sumRaw / read)

                    // Smoothed envelope (fast rise, slow fall)
                    val target = rmsFiltered * 8000.0
                    envelope = if (target > envelope) envelope * 0.3 + target * 0.7
                               else envelope * 0.85 + target * 0.15

                    // Always track rolling max for normalization
                    rollingMax = max(rollingMax * 0.998, envelope)
                    if (rollingMax < 5.0) rollingMax = 5.0

                    var level: Double
                    if (sampleData != null && corrFull) {
                        // Cross-correlation with recorded sample
                        val reordered = FloatArray(corrWindow.size)
                        for (i in corrWindow.indices) reordered[i] = corrWindow[(corrPos + i) % corrWindow.size]
                        val corr = normalizedCrossCorr(reordered, sampleData!!)
                        // Normalize energy to 0..1 based on rolling max
                        val energyFactor = (envelope / rollingMax).coerceIn(0.0, 1.0)
                        level = (corr * 80.0 + energyFactor * 20.0).coerceIn(0.0, 100.0)
                    } else {
                        level = (envelope / rollingMax * 100.0).coerceIn(0.0, 100.0)
                    }
                    main.post { updateUi(level) }
                }
            } catch (e: Exception) {
                main.post { stateText.text = e.message ?: "" }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                try { rec.release() } catch (_: Exception) {}
            }
        }
        audioThread?.start()
    }

    /** Normalised cross-correlation (NCC) — two-pass: coarse then fine. Returns 0..1 */
    private fun normalizedCrossCorr(signal: FloatArray, template: FloatArray): Double {
        if (signal.size < template.size) return 0.0
        val n = template.size
        // Coarse pass: large step to find approximate region
        val coarseStep = max(1, n / 16)
        var coarseBest = 0.0; var coarsePos = 0
        var pos = 0
        while (pos <= signal.size - n) {
            var corr = 0.0; var normS = 0.0; var normT = 0.0
            for (j in 0 until n) {
                corr += signal[pos + j] * template[j].toDouble()
                normS += signal[pos + j].toDouble() * signal[pos + j]
                normT += template[j].toDouble() * template[j]
            }
            val denom = sqrt(normS * normT)
            val ncc = if (denom > 1e-10) abs(corr / denom) else 0.0
            if (ncc > coarseBest) { coarseBest = ncc; coarsePos = pos }
            pos += coarseStep
        }
        // Fine pass: step=1 around the best coarse position
        val fineStart = max(0, coarsePos - coarseStep)
        val fineEnd = min(signal.size - n, coarsePos + coarseStep)
        var best = coarseBest
        pos = fineStart
        while (pos <= fineEnd) {
            var corr = 0.0; var normS = 0.0; var normT = 0.0
            for (j in 0 until n) {
                corr += signal[pos + j] * template[j].toDouble()
                normS += signal[pos + j].toDouble() * signal[pos + j]
                normT += template[j].toDouble() * template[j]
            }
            val denom = sqrt(normS * normT)
            val ncc = if (denom > 1e-10) abs(corr / denom) else 0.0
            if (ncc > best) best = ncc
            pos++
        }
        return best
    }

    private fun updateUi(level: Double) {
        val prev = shownLevel
        shownLevel = prev * 0.5 + level * 0.5
        val pct = shownLevel.toInt()
        meter.setProgressCompat(pct, true)
        levelText.text = "$pct%"
        stateText.text = when {
            shownLevel > prev + 1.5 -> getString(R.string.snd_warmer)
            shownLevel < prev - 1.5 -> getString(R.string.snd_colder)
            else -> getString(R.string.snd_listening)
        }
    }

    private fun stopListening() {
        recording = false
        try { audioThread?.join(300) } catch (_: Exception) {}
        audioThread = null
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        ringStop()
    }
}
