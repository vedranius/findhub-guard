package com.findhubguard

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BLE proximity scanner — detects nearby BLE devices and reports RSSI.
 *
 * Google Find My Device tags broadcast BLE advertisements with service UUID 0xFEAA
 * (Eddystone).  While we can't decrypt the rotating address, we CAN detect that
 * a matching device is nearby and use RSSI as a rough proximity indicator.
 *
 * Usage:
 *   BleScanner.start(context) { rssi, name -> update UI }
 *   BleScanner.stop()
 */
object BleScanner {

    /** Known Google Find My service UUID (Eddystone-UID frame). */
    private const val EDDYSTONE_SERVICE_UUID = "0000FEAA-0000-1000-8000-00805F9B34FB"

    private val scanning = AtomicBoolean(false)
    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val handler = Handler(Looper.getMainLooper())

    /** Max age (ms) of a scan result before we consider it stale. */
    private const val STALE_MS = 8000L

    /** Last known strongest RSSI from a Google-like device. */
    @Volatile var lastRssi: Int = -100; private set
    @Volatile var lastDeviceName: String = ""; private set
    @Volatile var isNearby: Boolean = false; private set

    private var onResult: ((rssi: Int, name: String) -> Unit)? = null
    private var stalenessCheck: Runnable? = null

    fun start(ctx: Context, onResult: (rssi: Int, name: String) -> Unit) {
        if (scanning.getAndSet(true)) return
        this.onResult = onResult

        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: need BLUETOOTH_SCAN permission at runtime
            if (ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        }

        scanner = adapter.bluetoothLeScanner ?: return

        callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val rssi = result.rssi
                val name = device.name ?: device.address ?: ""
                val adv = result.scanRecord

                // Check if this looks like a Google Find My Device tag
                val isGoogleTag = isGoogleFindMyDevice(adv)

                if (isGoogleTag && rssi > lastRssi) {
                    lastRssi = rssi
                    lastDeviceName = name
                    isNearby = true
                    handler.post { onResult(rssi, name) }
                    resetStalenessCheck()
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning.set(false)
            }
        }

        try {
            val settings = android.bluetooth.le.ScanSettings.Builder()
                .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build()
            scanner?.startScan(null, settings, callback)
            startStalenessCheck()
        } catch (_: Exception) {
            scanning.set(false)
        }
    }

    fun stop() {
        if (!scanning.getAndSet(false)) return
        try { scanner?.stopScan(callback) } catch (_: Exception) {}
        callback = null
        scanner = null
        handler.removeCallbacksAndMessages(null)
        lastRssi = -100
        lastDeviceName = ""
        isNearby = false
    }

    private fun isGoogleFindMyDevice(adv: android.bluetooth.le.ScanRecord?): Boolean {
        if (adv == null) return false
        // Check for Eddystone-UID service UUID
        val uuids = adv.serviceUuids
        if (uuids != null) {
            for (uuid in uuids) {
                if (uuid.uuid.toString().equals(EDDYSTONE_SERVICE_UUID, ignoreCase = true)) return true
            }
        }
        // Check manufacturer data for Google's company ID (0x0157 = Google Inc.)
        val manufData = adv.getManufacturerSpecificData(0x0157)
        if (manufData != null && manufData.isNotEmpty()) return true
        // Also check 0x004C (Apple) — some Find My network tags use this
        val appleData = adv.getManufacturerSpecificData(0x004C)
        if (appleData != null && appleData.size > 2) {
            // Apple Find My network advertisements have specific patterns
            if (appleData[0].toInt() == 0x12 && appleData[1].toInt() == 0x10) return true
        }
        return false
    }

    private fun resetStalenessCheck() {
        stalenessCheck?.let { handler.removeCallbacks(it) }
        stalenessCheck = Runnable {
            isNearby = false
            lastRssi = -100
            onResult?.invoke(-100, "")
        }
        handler.postDelayed(stalenessCheck!!, STALE_MS)
    }

    private fun startStalenessCheck() {
        // Initial staleness check already set up per-result
    }

    /** Convert RSSI to a 0–100 proximity percentage (rough). */
    fun rssiToPercent(rssi: Int): Int {
        // Typical BLE range: -100 dBm (far) to -30 dBm (very close)
        return ((rssi + 100).coerceIn(0, 70) * 100.0 / 70.0).toInt()
    }

    /** Human-readable distance estimate from RSSI. */
    fun rssiToDistance(rssi: Int): String {
        return when {
            rssi > -50 -> "< 1 m"
            rssi > -65 -> "1–3 m"
            rssi > -75 -> "3–10 m"
            rssi > -85 -> "10–30 m"
            rssi > -95 -> "30–100 m"
            else -> "> 100 m"
        }
    }
}
