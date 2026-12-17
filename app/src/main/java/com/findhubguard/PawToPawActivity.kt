package com.findhubguard

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PawToPawActivity : AppCompatActivity() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var prefs: Prefs
    private lateinit var pairBox: View
    private lateinit var linkedBox: View
    private lateinit var codeEt: EditText
    private lateinit var baseEt: EditText
    private lateinit var pairBtn: MaterialButton
    private lateinit var pwStatus: TextView
    private lateinit var pwLastSync: TextView
    private lateinit var pwSelected: TextView
    private lateinit var pwError: TextView
    private lateinit var notifStatus: TextView
    private lateinit var notifBtn: MaterialButton
    private val fmt = SimpleDateFormat("dd.MM.yyyy. HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_paw_to_paw)
        prefs = Prefs(this)
        pairBox = findViewById(R.id.pairBox)
        linkedBox = findViewById(R.id.linkedBox)
        codeEt = findViewById(R.id.pairCode)
        baseEt = findViewById(R.id.pairBase)
        pairBtn = findViewById(R.id.pairBtn)
        pwStatus = findViewById(R.id.pwStatus)
        pwLastSync = findViewById(R.id.pwLastSync)
        pwSelected = findViewById(R.id.pwSelected)
        pwError = findViewById(R.id.pwError)
        notifStatus = findViewById(R.id.notifStatus)
        notifBtn = findViewById(R.id.notifBtn)
        baseEt.setText(prefs.pawBase)
        pairBtn.setOnClickListener { link() }
        findViewById<MaterialButton>(R.id.refreshBtn).setOnClickListener { refreshNow() }
        findViewById<MaterialButton>(R.id.unpairBtn).setOnClickListener { confirmUnpair() }
        notifBtn.setOnClickListener { FindHubNotificationService.openSettings(this) }
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
        if (prefs.pawLinked) {
            scope.launch {
                withContext(Dispatchers.IO) { try { Bridge.ensureFresh(applicationContext); Bridge.flush(applicationContext) } catch (_: Exception) {} }
                render()
            }
        }
    }

    private fun render() {
        val linked = prefs.pawLinked
        pairBox.visibility = if (linked) View.GONE else View.VISIBLE
        linkedBox.visibility = if (linked) View.VISIBLE else View.GONE
        val notifOn = FindHubNotificationService.isEnabled(this)
        notifStatus.text = getString(if (notifOn) R.string.notif_access_on else R.string.notif_access_off)
        notifBtn.text = getString(if (notifOn) R.string.notif_access_open else R.string.notif_access_btn)
        if (!linked) return
        pwStatus.text = getString(R.string.pw_connected_fmt, prefs.pawBase)
        pwLastSync.text = if (prefs.pawLastSync > 0)
            getString(R.string.pw_last_sync_fmt, fmt.format(Date(prefs.pawLastSync)))
        else getString(R.string.pw_last_sync_never)
        pwSelected.text = getString(R.string.pw_selected_fmt, prefs.pawSelected.size)
        val err = prefs.pawLastError
        pwError.text = if (err.isNotEmpty()) getString(R.string.pw_error_fmt, err) else ""
        pwError.visibility = if (err.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun link() {
        val code = codeEt.text.toString().trim()
        if (code.isEmpty()) { Toast.makeText(this, getString(R.string.pw_code_missing), Toast.LENGTH_SHORT).show(); return }
        val base = baseEt.text.toString().trim().ifEmpty { "https://paw-to-paw.com" }
        pairBtn.isEnabled = false
        scope.launch {
            val res = withContext(Dispatchers.IO) { Bridge.pair(applicationContext, base, code) }
            if (!res.optBoolean("ok")) {
                pairBtn.isEnabled = true
                Toast.makeText(this@PawToPawActivity, res.optString("error", getString(R.string.pw_link_error)), Toast.LENGTH_LONG).show()
                return@launch
            }
            withContext(Dispatchers.IO) {
                try { Bridge.syncDevices(applicationContext, Bridge.localTrackers()) } catch (_: Exception) {}
            }
            prefs.monitoring = true
            MonitorService.start(this@PawToPawActivity)
            codeEt.setText("")
            render()
            Toast.makeText(this@PawToPawActivity, getString(R.string.pw_linked), Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshNow() {
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    Bridge.syncDevices(applicationContext, Bridge.localTrackers())
                    Bridge.flush(applicationContext)
                } catch (_: Exception) {}
            }
            render()
        }
    }

    private fun confirmUnpair() {
        AlertDialog.Builder(this)
            .setTitle(R.string.pw_unlink_btn)
            .setMessage(R.string.pw_unlink_confirm)
            .setPositiveButton(R.string.pw_unlink_btn) { _, _ ->
                Bridge.unpair(this)
                render()
                Toast.makeText(this, getString(R.string.pw_unlinked), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
