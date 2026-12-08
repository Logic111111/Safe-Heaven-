package lk.safeheaven.trip

import android.content.Context
import android.os.BatteryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import lk.safeheaven.core.Fix
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.data.Prefs
import lk.safeheaven.mesh.MeshBroadcaster
import lk.safeheaven.net.SupabaseApi
import org.json.JSONArray
import org.json.JSONObject

/**
 * Delivers one alert to safe havens + trusted contacts: POST /alerts with the GPS trail (5 s x 2);
 * when the network fails, BLE mesh broadcast + SMS fallback + a network retry every 15 s.
 * Shared by the trip panic flow and the standalone Safe Community SOS.
 */
class AlertSender(
    private val context: Context,
    private val scope: CoroutineScope,
    val alertId: String,
    private val tripId: String?,
    private val plate: String?,
    private val startMs: Long,
    private val fixes: StateFlow<Fix?>,
) {
    private val prefs = Prefs.get(context)
    private val api = SupabaseApi.get(context)
    private val broadcaster = MeshBroadcaster(context)
    private val trail = JSONArray()
    private var trailJob: Job? = null
    private var meshRetryJob: Job? = null
    private var liveJob: Job? = null
    private var fallbackFix: Fix? = null

    /** Every server answer after delivery (who is coming, nearest havens). */
    var onUpdate: (JSONObject) -> Unit = {}

    fun startTrail() {
        // A position for the first POST if GPS has not answered yet; fetched aside so the alert never waits for it.
        scope.launch { if (fixes.value == null) fallbackFix = LocationHub.lastKnown(context) }
        trailJob = scope.launch {
            fixes.collect { fix ->
                if (fix == null) return@collect
                synchronized(trail) {
                    trail.put(
                        JSONObject().put("t", fix.timeMs).put("lat", fix.lat)
                            .put("lon", fix.lon).put("accuracy_m", fix.accuracyM),
                    )
                }
            }
        }
    }

    /**
     * One POST /alerts bounded at [timeoutMs] (create, or append the trail). Null when it failed. With no GPS
     * fix yet the alert goes without a position (never a fake 0,0): the server pages havens once one arrives.
     */
    suspend fun post(source: String, timeoutMs: Long = 5_000): JSONObject? {
        val fix = fixes.value ?: fallbackFix
        val payload = JSONObject()
            .put("alert_id", alertId)
            .put("trip_id", tripId ?: JSONObject.NULL)
            .put("source", source)
            .put("started_at", java.time.Instant.ofEpochMilli(startMs).toString())
            .put("points", synchronized(trail) { JSONArray(trail.toString()) })
        if (fix != null) payload.put("lat", fix.lat).put("lon", fix.lon).put("accuracy_m", fix.accuracyM)
        return withTimeoutOrNull(timeoutMs) {
            runCatching {
                api.ensureRegistered()
                api.postAlert(payload, timeoutMs = timeoutMs)
            }.onFailure { TripBus.log("alert POST failed: ${it.message}") }.getOrNull()
        }
    }

    /** Two quick direct attempts (10 s window); on success the live trail starts. */
    suspend fun deliver(): JSONObject? {
        for (attempt in 1..2) {
            post("direct")?.let {
                TripBus.log("alert delivered (attempt $attempt): havens=${it.optInt("havens_notified")}")
                startLive()
                return it
            }
            TripBus.log("alert attempt $attempt failed/timed out")
        }
        return null
    }

    /**
     * After delivery, keep the server up to date every 15 s: the tracking page, volunteers and havens follow
     * her latest position, and a first position missing at alert time still reaches the havens.
     * shortcut: resends the whole trail each time; send only new points if an alert can run for many hours.
     */
    private fun startLive() {
        liveJob?.cancel()
        liveJob = scope.launch {
            while (true) {
                delay(15_000)
                post("direct", 10_000)?.let { onUpdate(it) }
            }
        }
    }

    /** Offline: broadcast over BLE, text contacts when a SIM is present, retry the network every 15 s. */
    fun startMesh(onDelivered: suspend (JSONObject) -> Unit) {
        if (broadcaster.supported) {
            broadcaster.start(
                scope = scope,
                panicStartMs = startMs,
                plate = plate.orEmpty(),
                fix = { fixes.value },
                batteryPct = { batteryPct() },
                flags = { meshFlags() },
            )
        } else {
            TripBus.log("BLE advertising unsupported on this device; relying on SMS + retries")
        }
        meshRetryJob = scope.launch {
            var attempt = 0
            while (true) {
                delay(15_000)
                if (!api.configured) continue
                // Not gated on Android's "validated internet" flag: slow mobile data often works before it is set.
                // Each try gets longer (15 s up to 30 s) so a slow network can still complete sign-in and the POST.
                attempt++
                val ok = post("mesh", (10_000L + 5_000L * attempt).coerceAtMost(30_000L)) ?: continue
                TripBus.log("network returned; alert delivered from mesh mode")
                startLive()
                onDelivered(ok)
                return@launch
            }
        }
    }

    fun stopMesh() {
        meshRetryJob?.cancel()
        broadcaster.stop()
    }

    fun stopAll() {
        trailJob?.cancel()
        liveJob?.cancel()
        stopMesh()
    }

    private fun batteryPct(): Int {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return 0
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }

    private fun meshFlags(): Int {
        var f = MeshPacket.FLAG_PANIC or MeshPacket.FLAG_DURESS
        if (batteryPct() <= 15) f = f or MeshPacket.FLAG_LOW_BATTERY
        return f
    }
}
