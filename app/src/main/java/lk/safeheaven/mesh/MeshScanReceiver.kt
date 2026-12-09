package lk.safeheaven.mesh

import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.data.KeyVault
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.TripBus

/**
 * Receives filtered scan results (wakes even with the screen off). For each fresh packet:
 *  - any network -> POST the raw bytes to the mesh-relay Edge Function (up to 10 s, slow mobile data included)
 *  - no network, or the upload failed -> decrement TTL and re-advertise for 60 s, and keep the packet so the
 *    guard uploads it as soon as this phone is online again ([retryPending])
 *
 * The Demo Gateway toggle makes this instance ignore direct packets (hops == 0) and act purely as
 * an uploader of relayed packets (hops >= 1).
 */
class MeshScanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MeshScanner.ACTION_SCAN_RESULT) return
        val results = extractResults(intent)
        if (results.isEmpty()) return
        val prefs = Prefs.get(context)
        val api = SupabaseApi.get(context)
        val jobs = results.mapNotNull { result ->
            val payload = MeshScanner.manufacturerData(result.scanRecord?.bytes) ?: return@mapNotNull null
            // One malformed advert must never crash the app (and with it the SOS guard).
            runCatching { accept(context.applicationContext, prefs, api, payload) }.getOrNull()
        }
        if (jobs.isEmpty()) return
        // Stay alive until these uploads finish (they run side by side, ~10 s at most), even if a scan result
        // was what woke the app.
        val pending = goAsync()
        scope.launch {
            try { jobs.joinAll() } finally { pending.finish() }
        }
    }

    /** Fast checks only; the upload runs on its own so one slow network call never delays the next packet. */
    private fun accept(context: Context, prefs: Prefs, api: SupabaseApi, packet: ByteArray): Job? {
        val header = MeshPacket.parseHeader(packet) ?: return null
        if (header.type == MeshPacket.TYPE_ACK) {
            // A receipt for her SOS: only her key can check it (once per packet), and it is never relayed.
            if (header.senderId == prefs.meshSenderId && SeenCache.firstTime(header.senderId, header.counter) &&
                runCatching { MeshPacket.isAck(KeyVault.meshKeys(prefs), packet) }.getOrDefault(false)
            ) MeshAcks.heard(header.counter)
            return null
        }
        if (header.senderId == prefs.meshSenderId) return null // ignore our own broadcast
        if (prefs.gatewayOnlyRelayed && header.hops == 0) {
            TripBus.log("gateway: ignoring direct packet from ${header.senderId}")
            return null
        }
        if (!SeenCache.firstTime(header.senderId, header.counter)) return null
        TripBus.log("mesh rx sender=${header.senderId} ctr=${header.counter} hops=${header.hops} ttl=${header.ttl}")
        return scope.launch { relay(context, api, packet) }
    }

    private suspend fun relay(context: Context, api: SupabaseApi, packet: ByteArray) {
        // Not gated on Android's "validated internet" flag: slow or freshly connected mobile data often works before it.
        if (api.configured && api.hasNetwork()) {
            val sent = runCatching { api.meshRelay(packet, timeoutMs = 10_000) }
                .onSuccess { TripBus.log("relayed to server: ${it.optString("type", "ok")}") }
                .onFailure { TripBus.log("relay upload failed: ${it.message}") }
                .getOrNull()
            if (sent != null) {
                // Broadcast the server's receipt so her phone can tell her the SOS arrived.
                runCatching { java.util.Base64.getDecoder().decode(sent.optString("ack")) }.getOrNull()
                    ?.takeIf { MeshPacket.parseHeader(it)?.type == MeshPacket.TYPE_ACK }
                    ?.let { relayForward(context, it) }
                if (sent.optString("type") == "location") volunteerCheckNow(context)
                return
            }
        }
        reAdvertise(context, packet)
        keep(packet)
    }

    /** Offline forward: TTL-1, re-broadcast the newest packet until 60 s after the last one heard. */
    private fun reAdvertise(context: Context, packet: ByteArray) {
        val forwarded = MeshPacket.relayed(packet) ?: run {
            TripBus.log("mesh TTL spent, not forwarding")
            return
        }
        relayForward(context, forwarded)
        TripBus.log("offline relay: re-advertising for 60 s (ttl now ${forwarded[8].toInt()})")
    }

    private fun extractResults(intent: Intent): List<ScanResult> {
        val code = intent.getIntExtra(android.bluetooth.le.BluetoothLeScanner.EXTRA_ERROR_CODE, -1)
        if (code != -1) {
            TripBus.log("mesh scan error extra: $code")
            return emptyList()
        }
        val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(
                android.bluetooth.le.BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(android.bluetooth.le.BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)
        }
        return list ?: emptyList()
    }

    companion object {
        // Outlives each receiver instance; the always-on guard's foreground service keeps the process running.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val KEEP_MS = 10 * 60_000L
        private val waiting = ArrayDeque<Pair<ByteArray, Long>>()

        // One shared advertisement for forwarding and for receipts. A new one per packet (she sends one every second)
        // ran into Android's limit of a few advertisements per phone within seconds, and then nothing went out.
        @Volatile private var lastVolunteerCheckMs = 0L

        /**
         * A volunteer whose phone just heard an SOS is the closest help there is: ask the server now (it alerts her
         * with the usual nearby-SOS notification) instead of at the next 30 s / 3 min check.
         */
        private suspend fun volunteerCheckNow(context: Context) {
            val now = System.currentTimeMillis()
            if (!Prefs.get(context).volunteer || now - lastVolunteerCheckMs < 15_000) return
            lastVolunteerCheckMs = now
            runCatching { lk.safeheaven.sos.Volunteer.poll(context) }.onFailure { TripBus.log("volunteer check failed: ${it.message}") }
        }

        private var relayAdvertiser: MeshAdvertiser? = null
        private var relayStop: Job? = null

        @Synchronized
        private fun relayForward(context: Context, packet: ByteArray) {
            val adv = relayAdvertiser ?: MeshAdvertiser(context).also { relayAdvertiser = it }
            if (!adv.supported) return
            adv.broadcast(packet)
            relayStop?.cancel()
            relayStop = scope.launch {
                kotlinx.coroutines.delay(60_000)
                adv.stop()
            }
        }

        /** Holds a packet that could not be uploaded yet; [retryPending] sends it once there is network. */
        fun keep(packet: ByteArray) = synchronized(waiting) {
            val now = System.currentTimeMillis()
            waiting.addLast(packet to now)
            while (waiting.size > 60 || (waiting.isNotEmpty() && now - waiting.first().second > KEEP_MS)) waiting.removeFirst()
        }

        /** Uploads packets this phone heard but could not relay at the time. Called every 30 s by the guard. */
        suspend fun retryPending(context: Context) {
            val api = SupabaseApi.get(context)
            if (!api.configured || !api.hasNetwork()) return
            val now = System.currentTimeMillis()
            val batch = synchronized(waiting) { waiting.filter { now - it.second <= KEEP_MS }.also { waiting.clear() } }
            for ((packet, at) in batch) {
                if (runCatching { api.meshRelay(packet, timeoutMs = 10_000) }.isFailure) {
                    synchronized(waiting) { waiting.addLast(packet to at) }
                } else {
                    TripBus.log("held mesh packet relayed to server")
                }
            }
        }
    }
}
