package lk.safeheaven.band

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanResult
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import lk.safeheaven.R
import lk.safeheaven.ui.Lang
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.SosService
import lk.safeheaven.trip.Notifications
import lk.safeheaven.trip.TripBus
import java.util.UUID
import java.util.regex.Pattern

/**
 * Keeps the paired SafeBand wristband connected over BLE (Nordic UART service, one ASCII byte per
 * message). Holding the band's button sends 'S', which starts a Safe Community SOS. The phone
 * buzzes the band with [ALERT] when Trip Guard sees a route problem, [ACK] when it got the SOS
 * press and [DELIVERED] once the SOS reached the server.
 *
 * The band is paired through CompanionDeviceManager, which is also what allows this service to
 * start the SOS while the phone is locked in a bag (background foreground-service start).
 */
@SuppressLint("MissingPermission") // BLUETOOTH_CONNECT is granted during onboarding
class BandService : Service() {
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    @Volatile private var running = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || Prefs.get(this).bandAddress == null) {
            disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(Notifications.ID_BAND, Notifications.sync(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        running = true
        if (gatt == null) connect()
        return START_STICKY
    }

    private fun connect() {
        val address = Prefs.get(this).bandAddress ?: return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _status.value = getString(R.string.band_bt_off)
            return
        }
        _status.value = getString(R.string.band_searching)
        // autoConnect = true: Android reconnects whenever the band comes back in range.
        gatt = runCatching { adapter.getRemoteDevice(address).connectGatt(this, true, callback, BluetoothDevice.TRANSPORT_LE) }
            .onFailure { _status.value = getString(R.string.band_no_perm) }
            .getOrNull()
    }

    private fun disconnect() {
        running = false
        gatt?.close()
        gatt = null
        rx = null
        _status.value = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _status.value = getString(R.string.band_connected)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                rx = null
                g.close()
                gatt = null
                if (running) connect()
            }
        }

        @Suppress("DEPRECATION")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(SERVICE)
            if (service == null) {
                _status.value = getString(R.string.band_not_safeband)
                return
            }
            rx = service.getCharacteristic(RX)
            val tx = service.getCharacteristic(TX) ?: return
            g.setCharacteristicNotification(tx, true)
            tx.getDescriptor(CCCD)?.let { cccd ->
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(cccd)
                }
            }
            _status.value = getString(R.string.band_ready)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onMessage(value)
        }

        @Deprecated("Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            onMessage(c.value ?: return)
        }
    }

    private fun onMessage(value: ByteArray) {
        if (value.contains(SOS.code.toByte())) {
            TripBus.log("wristband: SOS button held")
            pressed(this)
        }
    }

    @Suppress("DEPRECATION")
    private fun write(cmd: Char) {
        val g = gatt ?: return
        val c = rx ?: return
        val bytes = byteArrayOf(cmd.code.toByte())
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            c.value = bytes
            g.writeCharacteristic(c)
        }
    }

    override fun onDestroy() {
        disconnect()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        // Nordic UART service: RX = phone writes to the band, TX = band notifies the phone.
        val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val SOS = 'S'       // band -> phone: button held 2 s
        const val ALERT = 'A'     // phone -> band: route problem, check your phone
        const val ACK = 'K'       // phone -> band: SOS press received
        const val DELIVERED = 'D' // phone -> band: SOS reached safe havens + contacts

        private const val ACTION_STOP = "stop"
        @Volatile private var instance: BandService? = null
        private val _status = MutableStateFlow<String?>(null)

        /** Null when no band is paired / service not running, else a one-line status. */
        val status: StateFlow<String?> = _status

        fun start(context: Context) {
            context.startForegroundService(Intent(context, BandService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, BandService::class.java).setAction(ACTION_STOP))
        }

        /** Buzzes the band if one is connected; silently does nothing otherwise. */
        fun send(cmd: Char) {
            runCatching { instance?.write(cmd) }
        }

        /** The band's SOS press (also the testing-tools "simulate" button). Re-sends if an SOS is running. */
        fun pressed(context: Context) {
            send(ACK)
            runCatching { SosService.trigger(context, "band") }
                .onFailure { TripBus.log("wristband SOS could not start: ${it.message}") }
        }

        /** System pairing dialog filtered to bands advertising as "SafeBand…". */
        fun pairingRequest(): AssociationRequest =
            AssociationRequest.Builder()
                .addDeviceFilter(BluetoothLeDeviceFilter.Builder().setNamePattern(Pattern.compile("SafeBand.*")).build())
                .setSingleDevice(true)
                .build()

        /** Reads the chosen band's address from the pairing dialog result. */
        @Suppress("DEPRECATION")
        fun addressFrom(data: Intent?): String? {
            data ?: return null
            if (Build.VERSION.SDK_INT >= 33) {
                data.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
                    ?.deviceMacAddress?.let { return it.toString().uppercase() }
            }
            return data.getParcelableExtra<ScanResult>(CompanionDeviceManager.EXTRA_DEVICE)?.device?.address
        }

        @Suppress("DEPRECATION")
        fun forget(context: Context) {
            val prefs = Prefs.get(context)
            val address = prefs.bandAddress ?: return
            runCatching { context.getSystemService(CompanionDeviceManager::class.java).disassociate(address) }
            prefs.bandAddress = null
            stop(context)
        }
    }
}
