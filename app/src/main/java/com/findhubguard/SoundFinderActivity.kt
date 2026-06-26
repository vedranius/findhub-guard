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
import kotlin.math.max
import kotlin.math.sqrt

/**
 * "Find by sound": triggers the tracker ring and uses the phone microphone to show a
 * loudness meter that rises as the user gets closer to the beep. This is a proximity
 * (warmer/colder) aid, NOT a direction arrow — Google tags have no UWB, so true
 * directional finding (like Apple Precision Finding) is not possible.
 */
class SoundFinderActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    private lateinit var meter: CircularProgressIndicator
    private lateinit var levelText: TextView
    private lateinit var stateText: TextView

    private var name: String? = null
    @Volatile private var recording = false
    private var audioThread: Thread? = null

    private var rollingMax = 200.0   // auto-gain reference (loudest recent)
    private var shownLevel = 0.0      // smoothed 0..100 for display

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sound_finder)

        meter = findViewById(R.id.meter)
        levelText = findViewById(R.id.level)
        stateText = findViewById(R.id.state)
        name = intent.getStringExtra("name")
        findViewById<TextView>(R.id.trackerName).text = name ?: ""

        findViewById<Button>(R.id.ringAgain).setOnClickListener { ringStart() }
        findViewById<Button>(R.id.stopClose).setOnClickListener { finish() }

        ringStart()
        ensureMicThenListen()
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

    private fun startListening() {
        if (recording) return
        recording = true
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
                    // first-difference high-pass emphasises the high-pitched beep over low rumble
                    var prev = buf[0].toInt()
                    var sum = 0.0
                    for (i in 1 until read) {
                        val cur = buf[i].toInt()
                        val d = (cur - prev).toDouble()
                        prev = cur
                        sum += d * d
                    }
                    val rms = sqrt(sum / (read - 1))
                    // auto-gain: track the loudest recent value, with slow decay + floor
                    rollingMax = max(rollingMax * 0.992, rms)
                    if (rollingMax < 150.0) rollingMax = 150.0
                    val level = (rms / rollingMax * 100.0).coerceIn(0.0, 100.0)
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
