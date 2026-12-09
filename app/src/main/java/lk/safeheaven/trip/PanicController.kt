package lk.safeheaven.trip

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import lk.safeheaven.data.AlertLog
import lk.safeheaven.blackbox.AudioChunker
import lk.safeheaven.blackbox.EvidenceStore
import lk.safeheaven.core.PanicEvent
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import java.io.File

/**
 * Executes the panic side-effects for [TripService]: the alert (via [AlertSender]: two 5 s
 * POST /alerts attempts, GPS trail, mesh + SMS fallback) and the evidence hash chain (plate photo
 * h0, then 5 s audio chunks).
 */
class PanicController(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val prefs = Prefs.get(context)
    private val api = SupabaseApi.get(context)

    private var audio: AudioChunker? = null
    private var evidence: EvidenceStore? = null
    private var sender: AlertSender? = null

    /**
     * Entry point for SILENT_PANIC: begins recording + trail and fires the first alert <5 s.
     * [resumed] = restarted mid-alarm: same alert id and evidence chain, contacts are not texted again.
     */
    fun onEnterSilentPanic(session: TripSession, resumed: Boolean = false) {
        val panicStartMs = System.currentTimeMillis()
        val alertId = session.alertId ?: java.util.UUID.randomUUID().toString()
        TripBus.setSession(session.copy(alertId = alertId, panicStartMs = panicStartMs))
        prefs.activeTripJson = TripBus.session.value?.toJson()

        val store = EvidenceStore(context, alertId, label = "Trip alarm")
        evidence = store
        val s = AlertSender(context, scope, alertId, session.tripId, session.plate, panicStartMs, TripBus.lastFix)
        s.onMeshStatus = { reached ->
            TripBus.log(if (reached) "trip alarm reached Safe Heaven through a phone nearby" else "no phone nearby confirmed the trip alarm in 60 s")
        }
        sender = s

        // Seq 0 = plate photo captured at trip start (its SHA-256 is h0), then the audio chunks.
        val photo = File(session.photoPath)
        val fix = TripBus.lastFix.value
        if (photo.exists() && store.counts().first == 0) {
            runBlocking { store.add("photo", photo.readBytes(), session.startMs, fix?.lat ?: 0.0, fix?.lon ?: 0.0) }
        }
        scope.launch(Dispatchers.IO) { store.flush(api) }
        audio = store.recordAudio(scope, api, { TripBus.lastFix.value })

        s.startTrail()
        // Server and Bluetooth start right away, side by side with the texts: neither waits for GPS or the other.
        val delivery = scope.async { s.deliver() }
        scope.launch {
            val logId = if (resumed) null else {
                // Texted at once with the position the phone already has; a precise one follows when GPS has it.
                val who = prefs.name.ifBlank { "Your contact" }
                val here = TripBus.lastFix.value ?: LocationHub.cached(context)
                SmsFallback.text(
                    context, "Trip alarm",
                    "SAFE HEAVEN ALERT: $who may be in danger. Vehicle ${session.plate}." +
                        (SmsFallback.trackLink(alertId)?.let { " Live: $it" } ?: "") + SmsFallback.mapText(here),
                    here?.lat, here?.lon,
                ).also { SmsFallback.preciseFollowUp(context, scope, who, here, TripBus.lastFix) }
            }
            val res = delivery.await()
            if (res != null && logId != null) AlertLog.setHavens(context, logId, res.optInt("havens_notified"))
            TripBus.send(if (res != null) PanicEvent.AlertDelivered else PanicEvent.AlertFailedTwice)
        }
    }

    fun onAlertSent() {
        // Havens + contacts are paged server-side by the alerts function; keep flushing evidence.
        scope.launch(Dispatchers.IO) { evidence?.flush(api) }
    }

    /** MESH_MODE: broadcast, retry the network every 15 s, SMS fallback when a SIM is present. */
    fun onEnterMesh() {
        sender?.startMesh {
            evidence?.flush(api)
            TripBus.send(PanicEvent.AlertDelivered)
        }
    }

    fun stopMesh() {
        sender?.stopMesh()
    }

    fun stopAll() {
        audio?.stop(); audio = null
        sender?.stopAll()
        scope.launch(Dispatchers.IO) { evidence?.flush(api) }
    }
}
