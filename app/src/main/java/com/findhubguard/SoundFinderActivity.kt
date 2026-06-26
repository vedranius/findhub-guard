package com.findhubguard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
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
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Find by sound" v3 — triggers the tracker ring and:
 *
 *  1. If a recorded sample exists → uses cross-correlation to match
 *     the specific beep pattern (Shazam-like).
 *  2. Otherwise → uses a wide bandpass filter (1.5–5 kHz) + envelope
 *     detection to pick up the beep.
 *
 *  Also shows GPS distance to the tracker's last known location.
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

    // --- bandpass filter state ---
    // Wider bandpass: 1.5–5 kHz @ 16 kHz sample rate
    // Designed for Google tracker beep (~2.5–3.5 kHz) with generous margins
    private val bpGain = 2.5
    // Biquad coefficients for ~3 kHz center, ~3.5 kHz bandwidth
    private val bpB = doubleArrayOf(0.12, 0.0, -0.12)
    private val bpA = doubleArrayOf(1.0, -1.65, 0.76)
    private val stage1 = doubleArrayOf(0.0, 0.0)
    private val stage2 = doubleArrayOf(0.0, 0.0)

    // --- sample correlation state ---
    private var sampleData: FloatArray? = null  // recorded beep sample (normalised)
    private var sampleRate = 16000

    companion object {
        private const val SAMPLE_FILE = "tracker_sample.raw"
        private const val SAMPLE_HEADER = 44  // skip WAV header if present
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sound_finder)

        meter = findViewById(R.id.meter)
        levelText = findViewById(R.id.level)
        stateText = findViewById(R.id.state)
        distText = findViewById(R.id.distText)
        name = intent.getStringExtra("name")
        findViewById<TextView>(R.id.trackerName).text = name ?: ""

        findViewById<Button>(R.id.ringAgain).setOnClickListener { ringStart() }
        findViewById<Button>(R.id.stopClose).setOnClickListener {
            ringStop()
            finish()
        }
        findViewById<Button>(R.id.recordSample).setOnClickListener { recordSampleDialog() }

        loadSample()
        ringStart()
        ensureMicThenListen()
        showDistance()
    }

    // ---- sample recording (Shazam-like) ----

    private fun sampleFile(): File = File(filesDir, SAMPLE_FILE)

    private fun loadSample() {
        val f = sampleFile()
        if (!f.exists() || f.length() < 1000) {
            sampleData = null
            return
        }
        try {
            val raw = f.readBytes()
            // Skip header if WAV (first 44 bytes are header)
            val offset = if (raw.size > 44 && raw[0] == 'R'.code.toByte() && raw[1] == 'I'.code.toByte()) SAMPLE_HEADER else 0
            val samples = ArrayList<Float>()
            var i = offset
            while (i < raw.size - 1) {
                val lo = raw[i].toInt() and 0xFF
                val hi = raw[i + 1].toInt()
                val s = (hi shl 8 or lo).toShort().toFloat() / 32768f
                samples.add(s)
                i += 2
            }
            sampleData = if (samples.size >= 800) samples.toFloatArray() else null
        } catch (_: Exception) {
            sampleData = null
        }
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
        // First ring the tracker
        ringStart()

        Thread {
            Thread.sleep(1500) // wait for beep to start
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

            val captureBuf = ArrayList<Short>()
            val buf = ShortArray(bufSize)
            try {
                rec.startRecording()
                val deadline = System.currentTimeMillis() + 4000  // record 4 seconds
                while (recordingSample && System.currentTimeMillis() < deadline) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) {
                        for (i in 0 until read) captureBuf.add(buf[i])
                    }
                }
            } catch (_: Exception) {} finally {
                try { rec.stop() } catch (_: Exception) {}
                try { rec.release() } catch (_: Exception) {}
            }

            if (captureBuf.size >= 1600) {
                // Find the loudest segment (the beep)
                val arr = captureBuf.map { it.toFloat() / 32768f }.toFloatArray()
                val segLen = 1600  // 100ms segment
                var bestSum = 0.0; var bestIdx = 0
                for (i in 0..arr.size - segLen step segLen / 4) {
                    var s = 0.0
                    for (j in i until min(i + segLen, arr.size)) s += arr[j] * arr[j]
                    if (s > bestSum) { bestSum = s; bestIdx = i }
                }
                val sample = arr.copyOfRange(bestIdx, min(bestIdx + segLen, arr.size))
                // Normalize
                val peak = sample.maxOfOrNull { abs(it) } ?: 1f
                val normalized = sample.map { it / max(peak, 0.01f) }.toFloatArray()
                sampleData = normalized

                // Save to file
                try {
                    val f = sampleFile()
                    f.delete()
                    val raf = RandomAccessFile(f, "rw")
                    for (s in normalized) {
                        val v = (s * 32767).toInt().coerceIn(-32768, 32767).toShort()
                        raf.writeShort(v.toInt())
                    }
                    raf.close()
                } catch (_: Exception) {}
            }

            recordingSample = false
            main.post {
                stateText.text = if (sampleData != null) getString(R.string.snd_sample_saved)
                else getString(R.string.snd_sample_failed)
            }
            ringStop()
        }.start()
    }

    /** Cross-correlation: compare live audio window against the stored sample. */
    private fun crossCorrelate(live: FloatArray, sample: FloatArray): Double {
        if (live.size < sample.size) return 0.0
        var best = 0.0
        val step = max(1, sample.size / 4)
        var i = 0
        while (i <= live.size - sample.size) {
            var corr = 0.0
            var normL = 0.0; var normS = 0.0
            for (j in sample.indices) {
                corr += live[i + j] * sample[j]
                normL += live[i + j] * live[i + j]
                normS += sample[j] * sample[j]
            }
            val denom = sqrt(normL * normS)
            val ncc = if (denom > 1e-10) abs(corr / denom) else 0.0
            if (ncc > best) best = ncc
            i += step
        }
        return best
    }

    // ---- distance display ----

    private fun showDistance() {
        val n = name ?: return
        scope.launch {
            val db = withContext(Dispatchers.IO) {
                File(filesDir, "findhub_guard.db").absolutePath
            }
            val phone = withContext(Dispatchers.IO) { Loc.last(this@SoundFinderActivity) }
            if (phone == null) {
                distText.text = getString(R.string.snd_dist_no_phone)
                return@launch
            }
            try {
                val res = withContext(Dispatchers.IO) {
                    JSONObject(App.py().callAttr("history", db, n, 1).toString())
                }
                val arr = res.optJSONArray("events")
                if (arr == null || arr.length() == 0) {
                    distText.text = getString(R.string.snd_dist_no_location)
                    return@launch
                }
                val last = arr.getJSONObject(arr.length() - 1)
                val tLat = last.getDouble("lat"); val tLon = last.getDouble("lon")
                val d = haversineM(phone.first, phone.second, tLat, tLon)
                val ds = if (d >= 1000) String.format("%.1f km", d / 1000.0)
                         else String.format("%.0f m", d)
                distText.text = getString(R.string.snd_dist_fmt, ds)
            } catch (_: Exception) {
                distText.text = getString(R.string.snd_dist_no_location)
            }
        }
    }

    private fun haversineM(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(la1); val p2 = Math.toRadians(la2)
        val dp = Math.toRadians(la2 - la1); val dl = Math.toRadians(lo2 - lo1)
        val a = sin(dp / 2) * sin(dp / 2) +
                cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * Math.asin(min(1.0, sqrt(a)))
    }

    // ---- mic + audio processing ----

    private fun ensureMicThenListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 71)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 71) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startListening()
            else stateText.text = getString(R.string.snd_no_mic)
        }
    }

    private fun ringStart() {
        val n = name ?: return
        stateText.text = getString(R.string.snd_finding)
        scope.launch {
            withContext(Dispatchers.IO) {
                try { App.py().callAttr("play_sound", n) } catch (_: Exception) {}
            }
        }
    }

    private fun ringStop() {
        val n = name ?: return
        scope.launch {
            withContext(Dispatchers.IO) {
                try { App.py().callAttr("stop_sound", n) } catch (_: Exception) {}
            }
        }
    }

    private fun biquad(input: Double, b: DoubleArray, a: DoubleArray, w: DoubleArray): Double {
        val y = b[0] * input + w[0]
        w[0] = b[1] * input - a[1] * y + w[1]
        w[1] = b[2] * input - a[2] * y
        return y
    }

    private fun resetFilter() {
        stage1[0] = 0.0; stage1[1] = 0.0
        stage2[0] = 0.0; stage2[1] = 0.0
    }

    private fun startListening() {
        if (recording) return
        recording = true
        resetFilter()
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

            // Rolling buffer for cross-correlation (last 1600 samples = 100ms)
            val corrBuf = FloatArray(1600)
            var corrBufPos = 0
            var corrBufFull = false

            val buf = ShortArray(bufSize)
            try {
                rec.startRecording()
                while (recording) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read <= 1) continue

                    var sumFiltered = 0.0
                    var sumRaw = 0.0
                    val liveSegment = FloatArray(read)

                    for (i in 0 until read) {
                        val sample = buf[i].toDouble() / 32768.0
                        liveSegment[i] = sample.toFloat()
                        sumRaw += sample * sample

                        // Bandpass filter
                        val s1 = biquad(sample * bpGain, bpB, bpA, stage1)
                        val s2 = biquad(s1, bpB, bpA, stage2)
                        sumFiltered += s2 * s2

                        // Fill correlation buffer
                        corrBuf[corrBufPos] = sample.toFloat()
                        corrBufPos = (corrBufPos + 1) % corrBuf.size
                        if (corrBufPos == 0) corrBufFull = true
                    }

                    val rmsFiltered = sqrt(sumFiltered / read) * 1000.0
                    val rmsRaw = sqrt(sumRaw / read) * 1000.0

                    // --- Detection strategy ---
                    var level: Double
                    if (sampleData != null && corrBufFull) {
                        // Shazam-like: cross-correlate with recorded sample
                        val reordered = FloatArray(corrBuf.size)
                        for (i in corrBuf.indices) reordered[i] = corrBuf[(corrBufPos + i) % corrBuf.size]
                        val corr = crossCorrelate(reordered, sampleData!!)
                        // corr is 0.0–1.0 (NCC), scale to 0–100
                        level = (corr * 150.0).coerceIn(0.0, 100.0)
                    } else {
                        // Fallback: bandpass energy
                        rollingMax = max(rollingMax * 0.995, rmsFiltered)
                        if (rollingMax < 30.0) rollingMax = 30.0
                        level = (rmsFiltered / rollingMax * 100.0).coerceIn(0.0, 100.0)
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

    private fun updateUi(level: Double) {
        val prev = shownLevel
        shownLevel = prev * 0.55 + level * 0.45
        val pct = shownLevel.toInt()
        meter.setProgressCompat(pct, true)
        levelText.text = "$pct%"
        stateText.text = when {
            shownLevel > prev + 1.0 -> getString(R.string.snd_warmer)
            shownLevel < prev - 1.0 -> getString(R.string.snd_colder)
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
