package lk.safeheaven.sos

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import lk.safeheaven.R
import lk.safeheaven.ui.Lang
import lk.safeheaven.band.BandService
import lk.safeheaven.core.Fix
import lk.safeheaven.core.PressPattern
import lk.safeheaven.data.AlertLog
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.AlertSender
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.trip.Notifications
import lk.safeheaven.trip.SmsFallback
import lk.safeheaven.trip.TripBus
import org.json.JSONObject
import java.util.UUID

/**
 * Safe Community SOS, independent of trips, and the always-on guard that makes it reachable
 * without the app: pressing the power button 3 times fast (3 screen toggles in 3 s) fires it.
 *
 * Triggering texts every trusted contact from this phone, pages nearby safe havens with a live GPS
 * trail (BLE mesh when offline) and keeps running, across app kills and reboots, until she verifies
 * she is safe. Triggering again while active re-texts with the current location.
 */
class SosService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val fix get() = _fix
    private val presses = PressPattern()
    private lateinit var prefs: Prefs
    private var sender: AlertSender? = null
    private var locationJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStatus: String? = null

    private val screenToggles = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // The proximity sensor toggles the screen during calls; never count those.
            val mode = getSystemService(AudioManager::class.java)?.mode
            if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) return
            if (presses.onPress(SystemClock.elapsedRealtime())) {
                TripBus.log("power button pressed 3x: SOS")
                buzz()
                trigger("power")
            }
        }
    }

    /** At 10% battery, while an SOS, trip or check-in runs, text the circle her last location once. */
    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return
            val pct = level * 100 / scale
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL || pct > 20) {
                prefs.lowBatteryTexted = false // re-arm
                return
            }
            val active = sender != null || TripBus.session.value != null || CheckIn.active
            if (pct > 10 || !active || prefs.lowBatteryTexted) return
            prefs.lowBatteryTexted = true
            scope.launch {
                val here = currentFix()
                SmsFallback.text(
                    this@SosService, "Low battery",
                    "${who()}'s phone battery is at $pct%. If she goes quiet, this is her last location.${linkText(here, "Map")}" +
                        prefs.sosAlertId?.let { live(it) }.orEmpty(),
                    here?.lat, here?.lon,
                )
            }
        }
    }

    /** Switching Bluetooth off (Airplane Mode) drops the relay scan for good: start it again the moment it is back on. */
    private val bluetoothOn = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1) != android.bluetooth.BluetoothAdapter.STATE_ON) return
            if (prefs.onboarded) runCatching { lk.safeheaven.mesh.MeshScanner(c).restart() }
        }
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        instance = this
        // Screen on/off are protected system broadcasts, so no export flag is needed.
        registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registerReceiver(screenToggles, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        registerReceiver(bluetoothOn, IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED))
        _guarding.value = true
        // Volunteers: look for members' SOS nearby, more often while the screen is on. Skipped during her own SOS.
        scope.launch {
            val power = getSystemService(PowerManager::class.java)
            while (isActive) {
                if (prefs.volunteer && sender == null) {
                    runCatching { Volunteer.poll(this@SosService) }.onFailure { TripBus.log("volunteer check failed: ${it.message}") }
                }
                delay(if (power.isInteractive) 30_000 else 180_000)
            }
        }
        // The moment a way out returns: failed SOS texts go now (not after their backoff of up to 10 min), and packets
        // this phone holds for strangers go to the server now (not at the next 30 s check).
        scope.launch {
            lk.safeheaven.net.Reconnect.signal.collect {
                TripBus.log("mobile signal back: resending failed texts now")
                runCatching { SmsFallback.retryDue(this@SosService, signalBack = true) }
            }
        }
        scope.launch {
            lk.safeheaven.net.Reconnect.internet.collect {
                runCatching { lk.safeheaven.mesh.MeshScanReceiver.retryPending(this@SosService) }
            }
        }
        // Delivery upkeep, even with the app closed: re-send failed texts, clear ended alerts on the server,
        // and keep the sign-in fresh so an SOS never spends its first seconds signing in.
        scope.launch {
            val api = SupabaseApi.get(this@SosService)
            var ticks = 0
            while (isActive) {
                // Every 20 min (and once now): a long-running Bluetooth scan gets silently downgraded by Android.
                if (ticks++ % 40 == 0 && prefs.onboarded) runCatching { lk.safeheaven.mesh.MeshScanner(this@SosService).restart() }
                runCatching { SmsFallback.retryDue(this@SosService) }
                runCatching { lk.safeheaven.mesh.MeshScanReceiver.retryPending(this@SosService) }
                if (api.configured) {
                    // At start and every 6 h: re-register, which repairs a phone whose account lost its profile.
                    if (ticks % 720 == 1 && prefs.onboarded) runCatching { api.register() }.onFailure { TripBus.log("re-register failed: ${it.message}") }
                    resolvePending(api)
                    if (api.isOnline()) runCatching { api.token() }
                }
                delay(30_000)
            }
        }
    }

    private suspend fun resolvePending(api: SupabaseApi) {
        for (entry in prefs.pendingResolves) {
            val alertId = entry.substringBefore(':')
            val body = JSONObject().put("alert_id", alertId).put("resolve", true)
            entry.substringAfter(':', "").takeIf { it.isNotBlank() }?.let { body.put("trip_id", it) }
            if (runCatching { api.postAlert(body, 10_000) }.isSuccess) {
                prefs.pendingResolves = prefs.pendingResolves - entry
                TripBus.log("alert $alertId marked resolved on the server")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_TRIGGER -> trigger(intent.getStringExtra(EXTRA_SOURCE) ?: "app", intent.getBooleanExtra(EXTRA_HIDDEN, false))
            ACTION_STOP -> stopSos(intent.getBooleanExtra(EXTRA_HIDDEN, false))
            else -> if (prefs.sosAlertId != null) scope.launch { lock.withLock { if (sender == null) begin(resumed = true) } }
        }
        return START_STICKY
    }

    private fun goForeground() {
        val n = Notifications.sync(this)
        val located = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val device = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        // A background restart may be refused the location type; the guard still runs without it.
        runCatching { startForeground(Notifications.ID_SOS, n, if (located) device or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else device) }
            .recoverCatching { startForeground(Notifications.ID_SOS, n, device) }
            .onFailure { TripBus.log("guard could not enter foreground: ${it.message}") }
    }

    /** [hidden] = started under duress: runs and texts as usual, but every screen behaves as if nothing happened. */
    fun trigger(source: String, hidden: Boolean = false) {
        scope.launch {
            lock.withLock {
                if (hidden) prefs.sosHidden = true
                if (sender == null) begin(resumed = false, hidden = hidden) else if (!hidden) again(source)
            }
        }
    }

    private suspend fun begin(resumed: Boolean, hidden: Boolean = false) {
        val alertId = (if (resumed) prefs.sosAlertId else null) ?: UUID.randomUUID().toString()
        val startMs = if (resumed && prefs.sosStartMs > 0) prefs.sosStartMs else System.currentTimeMillis()
        prefs.sosAlertId = alertId
        prefs.sosStartMs = startMs
        if (!resumed) prefs.sosHidden = hidden
        _startedAt.value = startMs
        _lastLogId.value = prefs.sosLogId

        // During a Trip Guard trip the SOS carries the vehicle plate; the trip itself keeps running.
        val trip = TripBus.session.value
        val s = AlertSender(this, scope, alertId, trip?.tripId, trip?.plate, startMs, fix)
        s.onUpdate = { absorb(it) }
        s.onMeshStatus = { reached ->
            publish(if (reached) getString(R.string.svc_reached_nearby) else getString(R.string.svc_no_nearby, Emergency.POLICE))
        }
        sender = s
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "safeheaven:sos")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        locationJob = scope.launch { LocationHub.fixes(this@SosService).collect { fix.value = it } }
        s.startTrail()
        publish(getString(if (resumed) R.string.svc_still_active else R.string.svc_sending))
        BandService.send(BandService.ACK)

        // Server and Bluetooth first: nothing here waits for GPS or for the texts.
        scope.launch {
            val ok = s.deliver()
            if (ok != null) delivered(ok)
            else {
                publish(getString(R.string.svc_offline))
                s.startMesh { delivered(it) }
            }
        }

        if (!resumed) {
            // Texted at once with the position the phone already has; a precise one follows when GPS has it.
            val here = fix.value ?: LocationHub.cached(this)
            val vehicle = trip?.plate?.let { " I'm in vehicle $it." } ?: ""
            val logId = SmsFallback.text(
                this, "SOS",
                "SOS from ${who()}: I need help.$vehicle${live(alertId)}${linkText(here, "Map")}",
                here?.lat, here?.lon,
            )
            prefs.sosLogId = logId
            _lastLogId.value = logId
            SmsFallback.preciseFollowUp(this, scope, who(), here, fix)
        }
    }

    private suspend fun again(source: String) {
        prefs.sosHidden = false
        val here = fix.value ?: LocationHub.cached(this)
        val logId = SmsFallback.text(
            this, "SOS sent again",
            "SOS again from ${who()}: I still need help.${prefs.sosAlertId?.let { live(it) }.orEmpty()}${linkText(here, "Map")}",
            here?.lat, here?.lon,
        )
        prefs.sosLogId = logId
        _lastLogId.value = logId
        BandService.send(BandService.ACK)
        lastStatus?.let { _status.value = it }
        TripBus.log("SOS sent again ($source)")
        sender?.post("direct")?.let {
            AlertLog.setHavens(this, logId, it.optInt("havens_notified"))
            absorb(it)
        }
    }

    /** Who is coming and the closest havens, from any alerts response. */
    private fun absorb(res: JSONObject) {
        val who = Help.responders(res)
        if (who.size > _responders.value.size) BandService.send(BandService.DELIVERED) // buzz: someone is coming
        _responders.value = who
        Help.havens(res).takeIf { it.isNotEmpty() }?.let { _havens.value = it }
    }

    private fun delivered(res: JSONObject) {
        absorb(res)
        sender?.stopMesh()
        val havens = res.optInt("havens_notified")
        prefs.sosLogId?.let { AlertLog.setHavens(this, it, havens) }
        publish(
            if (havens > 0) getString(R.string.svc_havens, havens) else getString(R.string.svc_reached),
        )
        BandService.send(BandService.DELIVERED)
        // From here AlertSender keeps the server's trail live every 15 s and hands answers to absorb().
    }

    /** [hidden] = Duress PIN: every screen shows "stopped", the alert keeps running. */
    fun stopSos(hidden: Boolean) {
        scope.launch {
            lock.withLock {
                if (hidden) {
                    prefs.sosHidden = true
                    _status.value = null
                    TripBus.log("SOS hidden (duress)")
                    return@withLock
                }
                val s = sender
                val endedId = prefs.sosAlertId
                sender = null
                locationJob?.cancel()
                s?.stopAll()
                runCatching { wakeLock?.release() }
                if (prefs.sosAlertId != null) SmsFallback.text(this@SosService, "I'm safe", "${who()} is safe now. Thank you for looking out.", null, null)
                prefs.sosAlertId = null
                prefs.sosLogId = null
                prefs.sosHidden = false
                lastStatus = null
                _status.value = null
                _lastLogId.value = null
                _responders.value = emptyList()
                _havens.value = emptyList()
                // Kept until the server confirms, so a "safe" pressed offline still clears the alert later.
                if (endedId != null) {
                    prefs.pendingResolves = prefs.pendingResolves + endedId
                    val api = SupabaseApi.get(this@SosService)
                    if (api.configured) resolvePending(api)
                }
            }
        }
    }

    private fun publish(text: String) {
        lastStatus = text
        if (!prefs.sosHidden) _status.value = text
    }

    private suspend fun currentFix(): Fix? =
        fix.value ?: withTimeoutOrNull(5_000) { LocationHub.lastKnown(this@SosService) }

    private fun who() = prefs.name.ifBlank { "your contact" }

    private fun live(alertId: String) = SmsFallback.trackLink(alertId)?.let { " Live: $it" }.orEmpty()

    private fun linkText(f: Fix?, label: String) = SmsFallback.mapText(f, label)

    private fun buzz() {
        runCatching {
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenToggles) }
        runCatching { unregisterReceiver(battery) }
        runCatching { unregisterReceiver(bluetoothOn) }
        runCatching { wakeLock?.release() }
        scope.cancel()
        if (instance === this) instance = null
        _guarding.value = false
        super.onDestroy()
    }

    companion object {
        private const val ACTION_GUARD = "guard"
        private const val ACTION_TRIGGER = "trigger"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_HIDDEN = "hidden"
        @Volatile private var instance: SosService? = null

        private val _status = MutableStateFlow<String?>(null)
        private val _startedAt = MutableStateFlow(0L)
        private val _lastLogId = MutableStateFlow<String?>(null)
        private val _guarding = MutableStateFlow(false)
        private val _fix = MutableStateFlow<Fix?>(null)
        private val _responders = MutableStateFlow<List<Responder>>(emptyList())
        private val _havens = MutableStateFlow<List<NearHaven>>(emptyList())

        /** Contacts and havens who answered ("I'm on my way" / Accept). */
        val responders: StateFlow<List<Responder>> = _responders
        /** Closest safe havens to her current position. */
        val havens: StateFlow<List<NearHaven>> = _havens

        /** Null when no SOS is visible (none running, or hidden by the Duress PIN), else a status line. */
        val status: StateFlow<String?> = _status
        val startedAt: StateFlow<Long> = _startedAt
        /** [AlertLog] entry of the latest SOS text, for per-contact delivery status. */
        val lastLogId: StateFlow<String?> = _lastLogId
        /** Her latest GPS fix while an SOS runs, for the live map. */
        val location: StateFlow<Fix?> = _fix
        /** True while the power-button guard is listening. */
        val guarding: StateFlow<Boolean> = _guarding

        /** Starts the idle guard (power-button listener) and resumes a saved SOS. Safe to call repeatedly. */
        fun guard(context: Context) {
            runCatching { context.startForegroundService(Intent(context, SosService::class.java).setAction(ACTION_GUARD)) }
                .onFailure { TripBus.log("guard start refused: ${it.message}") }
        }

        /** Starts an SOS, or re-sends it when one is already running. */
        fun trigger(context: Context, source: String, hidden: Boolean = false) {
            val running = instance
            if (running != null) running.trigger(source, hidden)
            else context.startForegroundService(
                Intent(context, SosService::class.java).setAction(ACTION_TRIGGER).putExtra(EXTRA_SOURCE, source).putExtra(EXTRA_HIDDEN, hidden),
            )
        }

        fun stop(context: Context, hidden: Boolean) {
            val running = instance
            if (running != null) running.stopSos(hidden)
            else context.startForegroundService(Intent(context, SosService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_HIDDEN, hidden))
        }
    }
}
