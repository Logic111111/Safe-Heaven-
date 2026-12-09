package lk.safeheaven.mesh

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.trip.TripBus

/**
 * Broadcasts the 27-byte payload as manufacturer-specific data (test company id 0xFFFF) in a non-connectable,
 * legacy advertisement. It starts one advertising set and then only swaps its data for each new packet:
 * stopping and restarting the advertisement every second (the old way) makes some phones' Bluetooth stacks,
 * Xiaomi's among them, stop advertising after a while.
 */
class MeshAdvertiser(context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val ctx = context.applicationContext
    private var advertiser: BluetoothLeAdvertiser? = null
    @Volatile private var set: AdvertisingSet? = null
    @Volatile private var callback: AdvertisingSetCallback? = null
    /** The newest packet while the set is still starting; shown as soon as it has started. */
    @Volatile private var waiting: ByteArray? = null
    @Volatile private var startedAtMs = 0L

    val enabled: Boolean get() = adapter?.isEnabled == true

    /** False only when Bluetooth is on and the phone says it cannot advertise; while it is off, it is not known yet. */
    val supported: Boolean
        get() = adapter != null && (!enabled || adapter.isMultipleAdvertisementSupported)

    private fun hasPermission(): Boolean =
        android.os.Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED

    private fun dataFor(packet: ByteArray) = AdvertiseData.Builder()
        .setIncludeDeviceName(false)
        .setIncludeTxPowerLevel(false)
        .addManufacturerData(MeshPacket.COMPANY_ID, packet)
        .build()

    @SuppressLint("MissingPermission")
    fun broadcast(packet: ByteArray) {
        if (!hasPermission()) return
        // Bluetooth off kills the set without telling us: forget it, and start a fresh one once it is back on.
        if (!enabled) { if (callback != null) stop(); return }
        set?.let { running ->
            runCatching { running.setAdvertisingData(dataFor(packet)) }.onFailure { TripBus.log("BLE data update failed: ${it.message}") }
            return
        }
        if (callback != null) {
            if (System.currentTimeMillis() - startedAtMs < 5_000) { waiting = packet; return }
            TripBus.log("BLE advertising never started, trying again")
            stop() // the start was never confirmed: without this every later packet would wait forever
        }
        val adv = advertiser ?: adapter?.bluetoothLeAdvertiser?.also { advertiser = it } ?: return
        val cb = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(s: AdvertisingSet?, txPower: Int, status: Int) {
                if (callback !== this) return // a set we already gave up on
                if (status == ADVERTISE_SUCCESS && s != null) {
                    set = s
                    waiting?.let { w -> waiting = null; runCatching { s.setAdvertisingData(dataFor(w)) } }
                } else {
                    TripBus.log("BLE advertising set failed to start: $status")
                    callback = null // the next packet tries again
                }
            }

            override fun onAdvertisingSetStopped(s: AdvertisingSet?) {
                // Stopped by the system (not by stop()): clear it so the next packet starts a new set.
                if (callback === this) { set = null; callback = null }
            }
        }
        callback = cb
        startedAtMs = System.currentTimeMillis()
        val params = AdvertisingSetParameters.Builder()
            .setLegacyMode(true)
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_LOW) // ~100 ms: heard quickly
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
            .build()
        runCatching { adv.startAdvertisingSet(params, dataFor(packet), null, null, null, cb) }
            .onFailure { callback = null; TripBus.log("BLE advertise error: ${it.message}") }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!hasPermission()) return
        callback?.let { cb -> runCatching { advertiser?.stopAdvertisingSet(cb) } }
        advertiser = null // fetched again next time: the old handle may not survive a Bluetooth restart
        callback = null
        set = null
        waiting = null
    }
}
