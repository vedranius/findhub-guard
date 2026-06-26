package com.findhubguard

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Detailed help screen explaining every feature and button in the app. */
class HelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        findViewById<TextView>(R.id.helpText).text = buildHelpText()
    }

    private fun buildHelpText(): String {
        val nl = "\n\n"
        return buildString {
            // --- HEADER ---
            append("FindHub Guard v${BuildConfig.VERSION_NAME}")
            append(nl)

            // --- CHECK NOW ---
            append("▸ ${getString(R.string.check_now)}")
            append("\n")
            append(getString(R.string.help_check_now))
            append(nl)

            // --- RING ---
            append("▸ ${getString(R.string.ring_btn)}  (${getString(R.string.ring_hint)})")
            append("\n")
            append(getString(R.string.help_ring))
            append(nl)

            // --- NAVIGATE ---
            append("▸ ${getString(R.string.navigate_btn)}")
            append("\n")
            append(getString(R.string.help_navigate))
            append(nl)

            // --- SOUND FIND ---
            append("▸ ${getString(R.string.snd_find)}")
            append("\n")
            append(getString(R.string.help_sound))
            append(nl)

            // --- LIVE ---
            append("▸ ${getString(R.string.live_off)}")
            append("\n")
            append(getString(R.string.help_live))
            append(nl)

            // --- GUARD ---
            append("▸ ${getString(R.string.monitor_off)}  (${getString(R.string.app_subtitle)})")
            append("\n")
            append(getString(R.string.help_guard))
            append(nl)

            // --- ZONES ---
            append("▸ ${getString(R.string.zones_header)}")
            append("\n")
            append(getString(R.string.help_zones))
            append(nl)

            // --- INTERVAL ---
            append("▸ ${getString(R.string.section_interval)}")
            append("\n")
            append(getString(R.string.help_interval))
            append(nl)

            // --- SAVE ---
            append("▸ ${getString(R.string.save_btn)}")
            append("\n")
            append(getString(R.string.help_save))
            append(nl)

            // --- TIMELINE ---
            append("▸ ${getString(R.string.timeline_btn)}")
            append("\n")
            append(getString(R.string.help_timeline))
            append(nl)

            // --- LOG ---
            append("▸ ${getString(R.string.log_btn)}")
            append("\n")
            append(getString(R.string.help_log))
            append(nl)

            // --- SETTINGS ---
            append("▸ ${getString(R.string.settings_btn)}")
            append("\n")
            append(getString(R.string.help_settings))
            append(nl)

            // --- BLE PROXIMITY ---
            append("▸ BLE proximity")
            append("\n")
            append(getString(R.string.help_ble))
            append(nl)

            // --- TRACKER ICONS ---
            append("▸ Tracker icons")
            append("\n")
            append(getString(R.string.help_icons))
            append(nl)

            // --- LIMITATIONS ---
            append("━".repeat(30))
            append(nl)
            append("⚠ ${getString(R.string.help_limitations_title)}")
            append("\n")
            append(getString(R.string.help_limitations))
        }
    }
}
