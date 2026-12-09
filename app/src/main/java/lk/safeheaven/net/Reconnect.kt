package lk.safeheaven.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Fires the moment the phone has a way out again, so queued SOS work goes out at once instead of at its next retry
 * (up to 15 s for the internet, up to 10 min for a failed text). [internet]: a network came up. [signal]: the mobile
 * network is back in service, so texts can go.
 */
object Reconnect {
    private val _internet = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _signal = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val internet: SharedFlow<Unit> = _internet
    val signal: SharedFlow<Unit> = _signal

    private var watching = false
    private var inService = true // only a change into service counts; the first report sets it

    /** Once per process (called from the Application). Callbacks arrive on the main thread. */
    @Synchronized
    fun watch(context: Context) {
        if (watching) return
        watching = true
        val ctx = context.applicationContext
        ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { _internet.tryEmit(Unit) }
            },
        )
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return
        val onState = { s: ServiceState ->
            val now = s.state == ServiceState.STATE_IN_SERVICE
            if (now && !inService) _signal.tryEmit(Unit)
            inService = now
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                tm.registerTelephonyCallback(
                    ctx.mainExecutor,
                    object : TelephonyCallback(), TelephonyCallback.ServiceStateListener {
                        override fun onServiceStateChanged(s: ServiceState) = onState(s)
                    },
                )
            } else {
                @Suppress("DEPRECATION")
                tm.listen(
                    object : PhoneStateListener() {
                        @Deprecated("Deprecated in Java")
                        override fun onServiceStateChanged(s: ServiceState) = onState(s)
                    },
                    PhoneStateListener.LISTEN_SERVICE_STATE,
                )
            }
        }
    }
}
