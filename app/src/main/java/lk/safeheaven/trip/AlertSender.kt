package lk.safeheaven.trip

import android.content.Context
import android.os.BatteryManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import lk.safeheaven.BuildConfig
import lk.safeheaven.core.Fix
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.data.Prefs
import lk.safeheaven.mesh.MeshAcks
import lk.safeheaven.mesh.MeshBroadcaster
import lk.safeheaven.net.Reconnect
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
    /** Trail points the server already has; each POST sends only the ones after these. */
    @Volatile private var sentPoints = 0
    private var trailJob: Job? = null
    private var meshRetryJob: Job? = null
    private var liveJob: Job? = null
    private var fallbackFix: Fix? = null

    /** Every server answer after delivery (who is coming, nearest havens). */
    var onUpdate: (JSONObject) -> Unit = {}

    /** Offline: true once a phone nearby got the SOS to Safe Heaven (receipt), false when none did within 60 s. */
    var onMeshStatus: (Boolean) -> Unit = {}
    private var receiptJob: Job? = null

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
        // Only the points the server does not have yet: the whole trail every 5 s would grow to hundreds of KB.
        val (points, upTo) = synchronized(trail) {
            JSONArray().also { a -> for (i in sentPoints until trail.length()) a.put(trail.get(i)) } to trail.length()
        }
        val payload = JSONObject()
            .put("alert_id", alertId)
            .put("trip_id", tripId ?: JSONObject.NULL)
            .put("source", source)
            .put("started_at", java.time.Instant.ofEpochMilli(startMs).toString())
            .put("points", points)
        if (fix != null) payload.put("lat", fix.lat).put("lon", fix.lon).put("accuracy_m", fix.accuracyM)
        return withTimeoutOrNull(timeoutMs) {
            runCatching {
                api.ensureRegistered()
                api.postAlert(payload, timeoutMs = timeoutMs)
            }.onFailure { TripBus.log("alert POST failed: ${it.message}") }.getOrNull()
        }?.also { synchronized(trail) { sentPoints = maxOf(sentPoints, upTo) } } // a failed POST's points go next time
    }

    /**
     * Two quick direct attempts (10 s window); on success the live trail starts and any early Bluetooth
     * broadcast stops. Bluetooth runs alongside from the start ([broadcastSoon]), not only after these fail.
     */
    suspend fun deliver(): JSONObject? {
        broadcastSoon()
        for (attempt in 1..2) {
            post("direct")?.let {
                TripBus.log("alert delivered (attempt $attempt): havens=${it.optInt("havens_notified")}")
                earlyJob?.cancel()
                gatewayJob?.cancel()
                broadcaster.stop()
                startLive()
                return it
            }
            TripBus.log("alert attempt $attempt failed/timed out")
            firstTryFailed.complete(Unit)
        }
        return null
    }

    private var earlyJob: Job? = null
    private val firstTryFailed = CompletableDeferred<Unit>()

    /**
     * Bluetooth from the first second when this phone has no network at all. With a network it gives the direct
     * POST a head start (else a phone nearby could open a second, mesh-made alert for the same SOS) until that
     * first try fails or 2 s pass, whichever is sooner.
     */
    private fun broadcastSoon() {
        earlyJob = scope.launch {
            if (api.hasNetwork()) withTimeoutOrNull(2_000) { firstTryFailed.await() }
            else startGateway() // no network at all: the gateway text goes now too
            startBroadcast()
        }
    }

    private fun startBroadcast() {
        if (!broadcaster.supported) { // Bluetooth is on and the phone cannot advertise (while off it just waits)
            TripBus.log("BLE advertising unsupported on this device; relying on SMS + retries")
            return
        }
        broadcaster.start(
            scope = scope,
            panicStartMs = startMs,
            plate = plate.orEmpty(),
            fix = { fixes.value ?: fallbackFix },
            batteryPct = { batteryPct() },
            flags = { meshFlags() },
        )
    }

    /**
     * After delivery, keep the server up to date every 5 s: the tracking page, volunteers and havens follow
     * her latest position, and a first position missing at alert time still reaches the havens.
     */
    private fun startLive() {
        liveJob?.cancel()
        liveJob = scope.launch {
            while (true) {
                delay(5_000)
                post("direct", 10_000)?.let { onUpdate(it) }
            }
        }
    }

    /** Offline: broadcast over BLE, text contacts when a SIM is present, retry the network every 15 s. */
    private var gatewayJob: Job? = null

    /**
     * Offline path that reaches safe havens and volunteers anywhere with mobile signal: the same signed packets
     * as Bluetooth, texted to the SMS gateway phone, which forwards them to the server. Sent at once, then again
     * after 2 and 5 minutes with her newer position while she is still offline. Failed texts retry via the outbox.
     */
    private fun startGateway() {
        // Her own gateway number if she set one, else Safe Heaven's SMS number (forwards to the server).
        val number = prefs.gatewayNumber.trim().ifEmpty { BuildConfig.SMS_GATEWAY_NUMBER }
        if (number.isEmpty() || gatewayJob?.isActive == true) return
        gatewayJob = scope.launch {
            for (wait in listOf(0L, 120_000L, 180_000L)) {
                delay(wait)
                val f = fixes.value ?: fallbackFix
                val packets = listOf(MeshBroadcaster.locationPacket(prefs, startMs, f, batteryPct(), meshFlags())) +
                    listOfNotNull(plate?.takeIf { it.isNotBlank() }?.let { MeshBroadcaster.platePacket(prefs, it) })
                SmsFallback.textTo(
                    context, "SOS via gateway", listOf(lk.safeheaven.data.Contact("Safe Heaven gateway", number)),
                    lk.safeheaven.core.SmsRelayCode.encode(packets), f?.lat, f?.lon,
                )
                TripBus.log("SOS texted to the SMS gateway")
            }
        }
    }

    fun startMesh(onDelivered: suspend (JSONObject) -> Unit) {
        earlyJob?.cancel()
        startBroadcast() // no-op if the early broadcast is already running
        startGateway()
        receiptJob?.cancel()
        receiptJob = scope.launch {
            // No receipt within a minute: tell her plainly, then keep listening in case one comes later.
            if (withTimeoutOrNull(60_000) { MeshAcks.heardAt.first { it > 0 } } == null) onMeshStatus(false)
            MeshAcks.heardAt.first { it > 0 }
            onMeshStatus(true)
        }
        meshRetryJob = scope.launch {
            var attempt = 0
            while (true) {
                // Every 15 s, or at once when a network comes back (no waiting out the rest of the 15 s).
                withTimeoutOrNull(15_000) { Reconnect.internet.first() }
                if (!api.configured) continue
                // Not gated on Android's "validated internet" flag: slow mobile data often works before it is set.
                // Each try gets longer (15 s up to 30 s) so a slow network can still complete sign-in and the POST.
                attempt++
                val ok = post("mesh", (10_000L + 5_000L * attempt).coerceAtMost(30_000L)) ?: continue
                TripBus.log("network returned; alert delivered from mesh mode")
                receiptJob?.cancel() // delivered directly now; the Bluetooth receipt no longer matters
                startLive()
                onDelivered(ok)
                return@launch
            }
        }
    }

    fun stopMesh() {
        earlyJob?.cancel()
        receiptJob?.cancel()
        gatewayJob?.cancel()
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
