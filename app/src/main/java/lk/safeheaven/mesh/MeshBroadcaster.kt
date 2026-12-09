package lk.safeheaven.mesh

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lk.safeheaven.core.Fix
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.data.KeyVault
import lk.safeheaven.data.Prefs
import lk.safeheaven.trip.TripBus

/**
 * Victim broadcaster used in MESH_MODE. Alternates Type A (location) and Type B (plate) packets
 * every second, each freshly encrypted under the next monotonic counter (= AES-CTR nonce).
 */
class MeshBroadcaster(private val context: Context) {
    private val prefs = Prefs.get(context)
    private val advertiser = MeshAdvertiser(context)
    private var job: Job? = null

    val supported get() = advertiser.supported

    fun start(
        scope: CoroutineScope,
        panicStartMs: Long,
        plate: String,
        fix: () -> Fix?,
        batteryPct: () -> Int,
        flags: () -> Int,
    ) {
        if (job?.isActive == true) return
        MeshAcks.reset()
        job = scope.launch(Dispatchers.Default) {
            var sendPlate = false
            var wasOn: Boolean? = null
            var first = true
            while (isActive) {
                // Airplane Mode often switches Bluetooth off: keep waiting and start the moment it is back on.
                val on = advertiser.enabled
                if (on != wasOn) {
                    TripBus.log(if (on) "Bluetooth on: broadcasting SOS to phones nearby" else "Bluetooth is off: phones nearby cannot hear this SOS")
                    if (!on) advertiser.stop() // the set died with Bluetooth; a fresh one starts when it is back
                    wasOn = on
                }
                if (on) {
                    val packet = if (sendPlate) platePacket(prefs, plate)
                    else locationPacket(prefs, panicStartMs, fix(), batteryPct(), flags())
                    if (first) { MeshPacket.parseHeader(packet)?.let { MeshAcks.expectFrom(it.counter) }; first = false }
                    advertiser.broadcast(packet)
                    sendPlate = !sendPlate
                }
                delay(1_000)
            }
        }
        TripBus.log("mesh broadcast started (Type A/B every 1 s)")
    }

    fun stop() {
        job?.cancel()
        job = null
        advertiser.stop()
        TripBus.log("mesh broadcast stopped")
    }

    companion object {
        /** A signed Type A (location) packet under the next counter; no fix yet = 0,0 (the server ignores that position). */
        fun locationPacket(prefs: Prefs, panicStartMs: Long, f: Fix?, batteryPct: Int, flags: Int): ByteArray =
            MeshPacket.encode(
                KeyVault.meshKeys(prefs), prefs.meshSenderId, prefs.nextMeshCounter(), MeshPacket.INITIAL_TTL,
                MeshPacket.Body.Location(
                    lat = f?.lat ?: 0.0,
                    lon = f?.lon ?: 0.0,
                    secondsSincePanic = ((System.currentTimeMillis() - panicStartMs) / 1000).toInt(),
                    accuracyM = (f?.accuracyM ?: 0f).toInt(),
                    batteryPct = batteryPct,
                    flags = flags,
                ),
            )

        /** A signed Type B (vehicle plate) packet under the next counter. */
        fun platePacket(prefs: Prefs, plate: String): ByteArray =
            MeshPacket.encode(
                KeyVault.meshKeys(prefs), prefs.meshSenderId, prefs.nextMeshCounter(), MeshPacket.INITIAL_TTL,
                MeshPacket.Body.Plate(plate),
            )
    }
}
