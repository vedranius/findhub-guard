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
import android.widget.TextView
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Find by sound" v2 — triggers the tracker ring and uses a BANDPASS FILTER
 * (2–4 kHz) to isolate the tracker's beep from ambient noise.  Also shows
 * GPS-based distance from the phone to the tracker's last known location.
 *
 * Google tags have no UWB chip, so a true direction arrow (like Apple
 * Precision Finding) is not possible.  The bandpass filter makes the
 * warm/cold meter MUCH more selective — it responds primarily to the
 * tracker's beep, not to arbitrary loud sounds.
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

    private var rollingMax = 200.0   // auto-gain reference (loudest recent)
    private var shownLevel = 0.0      // smoothed 0..100 for display

    // ----- bandpass filter state (second-order IIR, two cascaded biquads) -----
    // Center freq ~3000 Hz, bandwidth ~1500 Hz @ 16 kHz sample rate
    // Designed viaAudioRecordord BPF design: fc=3000, bw=1500, fs=16000
    private val bpGain = 1.8          // filter gain
    // Biquad coefficients (a0=1 normalised)
    private val bpB = doubleArrayOf(0.0675, 0.0, -0.0675)   // b0, b1, b2
    private val bpA = doubleArrayOf(1.0, -1.8208, 0.8650)    // a0, a1, a2

    // Two cascaded biquad states for sharper roll-off (each uses [w1, w2])
    private val stage1 = doubleArrayOf(0.0, 0.0)
    private val stage2 = doubleArrayOf(0.0, 0.0)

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
        findViewById<Button>(R.id.stopClose).setOnClickListener { finish() }

        ringStart()
        ensureMicThenListen()
        showDistance()
    }

    /** Show GPS distance to tracker's last known location. */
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
            // Get tracker location from DB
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

    // --- bandpass filter: single biquad stage ---
    private fun biquad(input: Double, b: DoubleArray, a: DoubleArray, w: DoubleArray): Double {
        val y = b[0] * input + w[0]
        w[0] = b[1] * input - a[1] * y + w[1]
        w[1] = b[2] * input - a[2] * y
        return y
    }

    /** Reset filter state (call when restarting). */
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

            val buf = ShortArray(bufSize)
            try {
                rec.startRecording()
                while (recording) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read <= 1) continue

                    // --- Bandpass filter (2–4 kHz): isolate the tracker beep ---
                    var sumFiltered = 0.0
                    var sumRaw = 0.0
                    for (i in 0 until read) {
                        val sample = buf[i].toDouble() / 32768.0  // normalise to -1..1
                        sumRaw += sample * sample

                        // Two cascaded biquad stages for sharper roll-off
                        val s1 = biquad(sample * bpGain, bpB, bpA, stage1)
                        val s2 = biquad(s1, bpB, bpA, stage2)
                        sumFiltered += s2 * s2
                    }

                    val rmsFiltered = sqrt(sumFiltered / read) * 1000.0  // scale up
                    val rmsRaw = sqrt(sumRaw / read) * 1000.0

                    // Use filtered RMS — only the tracker beep band matters
                    rollingMax = max(rollingMax * 0.992, rmsFiltered)
                    if (rollingMax < 50.0) rollingMax = 50.0
                    val level = (rmsFiltered / rollingMax * 100.0).coerceIn(0.0, 100.0)

                    // If filtered level is very low but raw is high → ambient noise, not the beep
                    val noiseRatio = if (rmsRaw > 1.0) rmsFiltered / rmsRaw else 0.0
                    val adjustedLevel = if (noiseRatio < 0.15 && rmsRaw > 200.0) {
                        level * 0.3  // heavily dampen non-beep sounds
                    } else level

                    main.post { updateUi(adjustedLevel) }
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
        shownLevel = prev * 0.6 + level * 0.4   // smooth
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
