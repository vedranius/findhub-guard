package com.findhubguard

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class TrackerSettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var name: String
    private var soundEnter = ""
    private var soundExit = ""
    private lateinit var btnEnter: Button
    private lateinit var btnExit: Button

    private val REQ_ENTER = 11
    private val REQ_EXIT = 12

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)
        name = intent.getStringExtra("name") ?: ""
        val meta = prefs.getMeta(name)
        soundEnter = meta.optString("soundEnter")
        soundExit = meta.optString("soundExit")
        val leashSw = findViewById<android.widget.Switch>(R.id.leashEnabled)
        val leashMax = findViewById<EditText>(R.id.leashMax)
        leashSw.isChecked = meta.optBoolean("leashEnabled", false)
        leashMax.setText(meta.optInt("leashMax", 100).toString())
        val alertEvery = findViewById<EditText>(R.id.alertEvery)
        alertEvery.setText(meta.optInt("alertEvery", 30).toString())

        findViewById<TextView>(R.id.title).text = name

        val typeGroup = findViewById<RadioGroup>(R.id.type)
        typeGroup.check(if (meta.optString("type") == "pet") R.id.typePet else R.id.typeObject)

        val species = findViewById<EditText>(R.id.species)
        species.setText(meta.optString("species"))

        val swEnter = findViewById<android.widget.Switch>(R.id.notifyEnter)
        val swExit = findViewById<android.widget.Switch>(R.id.notifyExit)
        swEnter.isChecked = meta.optBoolean("notifyEnter", true)
        swExit.isChecked = meta.optBoolean("notifyExit", true)

        btnEnter = findViewById(R.id.soundEnter)
        btnExit = findViewById(R.id.soundExit)
        updateSoundLabels()
        btnEnter.setOnClickListener { pickSound(REQ_ENTER, soundEnter) }
        btnExit.setOnClickListener { pickSound(REQ_EXIT, soundExit) }

        findViewById<Button>(R.id.save).setOnClickListener {
            val m = JSONObject()
            m.put("type", if (typeGroup.checkedRadioButtonId == R.id.typePet) "pet" else "object")
            m.put("species", species.text.toString().trim())
            m.put("notifyEnter", swEnter.isChecked)
            m.put("notifyExit", swExit.isChecked)
            m.put("soundEnter", soundEnter)
            m.put("soundExit", soundExit)
            m.put("leashEnabled", leashSw.isChecked)
            m.put("leashMax", leashMax.text.toString().toIntOrNull() ?: 100)
            m.put("alertEvery", alertEvery.text.toString().toIntOrNull() ?: 30)
            prefs.setMeta(name, m)
            // Recreate channels so new sounds take effect.
            Notifications.applyChannel(this, name, "enter", m)
            Notifications.applyChannel(this, name, "exit", m)
            Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun pickSound(req: Int, current: String) {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,
            RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        if (current.isNotEmpty())
            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
        startActivityForResult(i, req)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data == null) return
        val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        val s = uri?.toString() ?: ""
        if (requestCode == REQ_ENTER) soundEnter = s else if (requestCode == REQ_EXIT) soundExit = s
        updateSoundLabels()
    }

    private fun ringtoneName(uri: String): String {
        if (uri.isEmpty()) return getString(R.string.sound_default)
        return try {
            RingtoneManager.getRingtone(this, Uri.parse(uri))?.getTitle(this) ?: uri
        } catch (e: Exception) { uri }
    }

    private fun updateSoundLabels() {
        btnEnter.text = getString(R.string.sound_enter_fmt, ringtoneName(soundEnter))
        btnExit.text = getString(R.string.sound_exit_fmt, ringtoneName(soundExit))
    }
}
