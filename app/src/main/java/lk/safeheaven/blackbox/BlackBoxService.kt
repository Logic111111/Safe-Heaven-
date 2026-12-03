package lk.safeheaven.blackbox

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import lk.safeheaven.R
import lk.safeheaven.ui.Lang
import lk.safeheaven.core.Fix
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.trip.Notifications
import java.util.UUID

/**
 * Black Box, independent of trips and SOS: records 5 s audio chunks into a hash-chained vault case
 * and uploads each one as soon as it closes. Queued chunks upload later if the phone is offline.
 */
class BlackBoxService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fix = MutableStateFlow<Fix?>(null)
    private var store: EvidenceStore? = null
    private var audio: AudioChunker? = null

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        val located = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= 30) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (located) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(Notifications.ID_BLACKBOX, Notifications.sync(this), type)
        } else {
            startForeground(Notifications.ID_BLACKBOX, Notifications.sync(this))
        }
        if (store == null) begin(located, intent?.getBooleanExtra(EXTRA_SOS, false) == true)
        return START_NOT_STICKY
    }

    private fun begin(located: Boolean, sos: Boolean) {
        forSos = sos
        val s = EvidenceStore(this, UUID.randomUUID().toString(), vault = true, label = if (sos) "SOS recording" else "Black Box recording")
        store = s
        if (located) scope.launch { LocationHub.fixes(this@BlackBoxService).collect { fix.value = it } }
        _status.value = getString(R.string.bb_recording)
        audio = s.recordAudio(scope, SupabaseApi.get(this), { fix.value }) {
            if (store != null) _status.value = statusLine(s)
        }
    }

    private fun statusLine(s: EvidenceStore): String {
        val (saved, uploaded) = s.counts()
        return getString(R.string.bb_status, saved, uploaded)
    }

    private fun finish() {
        val s = store
        store = null
        audio?.stop()
        audio = null
        _status.value = null
        forSos = false
        scope.launch {
            delay(1_500) // the recorder hands over its last chunk after stop()
            if (s != null) withTimeoutOrNull(20_000) { s.flush(SupabaseApi.get(this@BlackBoxService)) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        _status.value = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "stop"
        private const val EXTRA_SOS = "sos"

        /** True while the recording was started by an SOS (it then stops with the SOS). */
        @Volatile var forSos = false
            private set
        private val _status = MutableStateFlow<String?>(null)

        /** Null when not recording, else a one-line status for the UI. */
        val status: StateFlow<String?> = _status

        /** Call while an activity is visible (Android 14 microphone foreground-service rule). */
        fun start(context: Context, forSos: Boolean = false) {
            context.startForegroundService(Intent(context, BlackBoxService::class.java).putExtra(EXTRA_SOS, forSos))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, BlackBoxService::class.java).setAction(ACTION_STOP))
        }
    }
}
