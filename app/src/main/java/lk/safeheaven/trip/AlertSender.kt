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
    private var fallbackFix: Fix? = null

    fun startTrail() {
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

    /** One POST /alerts bounded at 5 s (create, or append the trail). Null when it failed. */
    suspend fun post(source: String): JSONObject? {
        val fix = fixes.value ?: fallbackFix ?: LocationHub.lastKnown(context).also { fallbackFix = it }
        val payload = JSONObject()
            .put("alert_id", alertId)
            .put("trip_id", tripId ?: JSONObject.NULL)
            .put("source", source)
            .put("started_at", java.time.Instant.ofEpochMilli(startMs).toString())
            .put("lat", fix?.lat ?: 0.0)
            .put("lon", fix?.lon ?: 0.0)
            .put("accuracy_m", fix?.accuracyM ?: 0f)
            .put("points", synchronized(trail) { JSONArray(trail.toString()) })
        return withTimeoutOrNull(5_000) {
            runCatching {
                api.ensureRegistered()
                api.postAlert(payload, timeoutMs = 5_000)
            }.getOrNull()
        }
    }

    /** Two direct attempts (10 s window). */
    suspend fun deliver(): JSONObject? {
        for (attempt in 1..2) {
            post("direct")?.let {
                TripBus.log("alert delivered (attempt $attempt): havens=${it.optInt("havens_notified")}")
                return it
            }
            TripBus.log("alert attempt $attempt failed/timed out")
        }
        return null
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
            while (true) {
                delay(15_000)
                if (!api.configured || !api.isOnline()) continue
                val ok = post("mesh") ?: continue
                TripBus.log("network returned; alert delivered from mesh mode")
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
        stopMesh()
    }

    /** Marks the alert resolved on the server (best effort). No trip_id: a running trip stays active. */
    suspend fun resolve() {
        if (!api.configured) return
        runCatching { api.postAlert(JSONObject().put("alert_id", alertId).put("resolve", true), 8_000) }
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
