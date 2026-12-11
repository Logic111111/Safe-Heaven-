package lk.safeheaven.trip

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lk.safeheaven.band.BandService
import lk.safeheaven.core.PanicEffect
import lk.safeheaven.R
import lk.safeheaven.core.ArrivalCheck
import lk.safeheaven.core.PanicEvent
import lk.safeheaven.core.PanicState
import lk.safeheaven.core.PanicStateMachine
import lk.safeheaven.core.Fix
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.Navigator
import lk.safeheaven.core.TripWatcher
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.safety.FakeShutdownActivity
import lk.safeheaven.safety.RouteMatcher
import lk.safeheaven.safety.SafetyCheckActivity

/**
 * Foreground service (types: location | microphone | connectedDevice) hosting the trip.
 *
 * Android 14 rule: a microphone-type foreground service cannot be started from the background, so
 * [start] must be called while the app is on screen at trip start. The notification shows route progress
 * (distance, arrival time, next turn, route picture), is hidden on the lock screen, and keeps updating the same
 * way during a silent alarm so nothing on screen gives the alarm away.
 */
class TripService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var machine: PanicStateMachine
    /** Set when the process died mid-check or mid-alarm: the restart resumes the same alarm. */
    private var resumePanic = false
    /** False when the kill hit an unanswered check: that alarm is new, so contacts still get texted. */
    private var alarmWasRunning = false
    private lateinit var prefs: Prefs
    private lateinit var api: SupabaseApi
    private lateinit var panic: PanicController
    private var session: TripSession? = null
    private var watcher: TripWatcher? = null
    private var watchJob: Job? = null
    private var countdownJob: Job? = null
    private var tokenJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var triggeredByExpiry = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(lk.safeheaven.ui.Lang.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        api = SupabaseApi.get(this)
        // Killed during a check counts as no answer; killed during an alarm keeps the alarm going.
        val saved = prefs.panicStateName?.let { runCatching { PanicState.valueOf(it) }.getOrNull() }
        resumePanic = saved == PanicState.SAFETY_CHECK || saved == PanicState.SILENT_PANIC ||
            saved == PanicState.ALERT_SENT || saved == PanicState.MESH_MODE
        alarmWasRunning = saved != PanicState.SAFETY_CHECK
        machine = PanicStateMachine(if (resumePanic) PanicState.SILENT_PANIC else PanicState.IDLE)
        panic = PanicController(this, scope)
        // Actor loop: every event is applied to the state machine one at a time.
        scope.launch {
            for (event in TripBus.events) handle(event)
        }
        scope.launch {
            for (updated in TripBus.sessionUpdates) {
                session = updated
                TripBus.setSession(updated)
                prefs.activeTripJson = updated.toJson()
                if (machine.state == PanicState.TRIP_ACTIVE) startWatching()
                TripBus.log("route updated (${updated.route.size} pts)")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        enterForeground()
        val s = session ?: prefs.activeTripJson?.let { runCatching { TripSession.fromJson(it) }.getOrNull() }
        if (s == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (session == null) {
            session = s
            TripBus.setSession(s)
            if (resumePanic) {
                resumePanic = false
                TripBus.log("restarted mid-alarm: resuming the silent alarm")
                TripBus.setState(PanicState.SILENT_PANIC)
                prefs.panicStateName = PanicState.SILENT_PANIC.name
                startWatching() // feeds TripBus.lastFix for the alert trail
                holdWakeLock()
                panic.onEnterSilentPanic(s, resumed = alarmWasRunning)
            } else if (machine.state == PanicState.IDLE) {
                TripBus.send(PanicEvent.TripStarted)
            }
        }
        return START_STICKY
    }

    private fun enterForeground() {
        val n = Notifications.sync(this)
        if (Build.VERSION.SDK_INT >= 30) {
            val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            // Android refuses the microphone (and maybe location) type on a background restart; keep the trip alive anyway.
            runCatching { startForeground(Notifications.ID_SYNC, n, if (mic) base or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else base) }
                .recoverCatching { startForeground(Notifications.ID_SYNC, n, base) }
                .recoverCatching { startForeground(Notifications.ID_SYNC, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
                .onFailure { TripBus.log("trip could not enter foreground: ${it.message}") }
        } else {
            startForeground(
                Notifications.ID_SYNC, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        }
    }

    // ───────────────────────── state machine driver ─────────────────────────

    private suspend fun handle(event: PanicEvent) {
        val t = machine.handle(event)
        if (!t.accepted) {
            TripBus.log("ignored $event in ${t.from}")
            return
        }
        if (event == PanicEvent.CountdownExpired) triggeredByExpiry = true
        TripBus.log("${t.from} -> ${t.to} on $event")
        TripBus.setState(t.to)
        prefs.panicStateName = t.to.name
        t.effects.forEach { run(it) }
        // "End trip" otherwise leaves the trip "active" on the server for good.
        if (event == PanicEvent.TripCancelled || event == PanicEvent.ForceEnded) markTrip("cancelled")
        if (t.to == PanicState.IDLE) shutDown()
    }

    private fun run(effect: PanicEffect) {
        when (effect) {
            PanicEffect.StartTripWatching -> startWatching()
            PanicEffect.StopTripWatching -> { watchJob?.cancel(); tokenJob?.cancel() }
            is PanicEffect.ShowSafetyCheck -> showSafetyCheck(effect)
            PanicEffect.DismissSafetyCheck -> dismissSafetyCheck()
            PanicEffect.SendArrivedSafely -> sendArrived()
            PanicEffect.StartSilentPanic -> startSilentPanic()
            PanicEffect.NotifyHavensAndContacts -> panic.onAlertSent()
            PanicEffect.StartMesh -> panic.onEnterMesh()
            PanicEffect.StopMesh -> panic.stopMesh()
            PanicEffect.StopPanicActions -> stopPanic()
        }
    }

    // ───────────────────────── trip watching ─────────────────────────

    private fun startWatching() {
        val s = session ?: return
        val matcher = RouteMatcher(s.route)
        val w = TripWatcher(
            destination = s.destination,
            startTimeMs = s.startMs,
            etaSeconds = s.etaSeconds,
            isOnRoute = matcher::isOnRoute,
        )
        watcher = w
        watchJob?.cancel()
        watchJob = scope.launch {
            LocationHub.fixes(this@TripService).collect { fix ->
                TripBus.setFix(fix)
                showProgress(s, fix)
                if (machine.state != PanicState.TRIP_ACTIVE) return@collect
                when (val v = w.onFix(fix)) {
                    TripWatcher.Verdict.Ok -> Unit
                    TripWatcher.Verdict.Arrived -> TripBus.send(PanicEvent.ArrivedAtDestination)
                    is TripWatcher.Verdict.Anomaly -> TripBus.send(PanicEvent.AnomalyDetected(v.reason))
                }
            }
        }
        // Keep the Supabase session fresh so the panic POST never pays for a token refresh.
        tokenJob?.cancel()
        tokenJob = scope.launch {
            while (isActive) {
                if (api.configured && api.isOnline()) runCatching { api.token() }
                delay(10 * 60_000L)
            }
        }
    }

    private var lastProgressMs = 0L

    /** Route progress in the trip notification; runs the same before and during a silent alarm. */
    private fun showProgress(s: TripSession, fix: Fix) {
        val now = System.currentTimeMillis()
        if (now - lastProgressMs < 4_000) return
        lastProgressMs = now
        val here = LatLng(fix.lat, fix.lon)
        val p = Navigator.progress(s.route, here, s.maneuvers)
        val title = getString(
            R.string.nav_notif_title, NavDisplay.distance(this, p.remainingM),
            NavDisplay.arrivalClock(this, Navigator.etaSeconds(p, s.etaSeconds)),
        )
        val next = p.next
        val text = if (next == null) NavDisplay.instruction(this, null)
        else getString(R.string.nav_in, NavDisplay.instruction(this, next), NavDisplay.distance(this, p.toNextM ?: 0.0))
        runCatching {
            getSystemService(NotificationManager::class.java).notify(
                Notifications.ID_SYNC,
                Notifications.tripProgress(this, title, text, p.doneFraction, NavDisplay.sketch(s.route, here, p.segment)),
            )
        }
    }

    // ───────────────────────── safety check ─────────────────────────

    private fun showSafetyCheck(e: PanicEffect.ShowSafetyCheck) {
        val deadline = System.currentTimeMillis() + e.countdownSeconds * 1000L
        TripBus.setCheck(deadline, e.reason)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(Notifications.ID_CHECK, Notifications.safetyCheck(this))
        BandService.send(BandService.ALERT)
        // Screen on and app visible: full-screen intents only heads-up, so open the pad directly.
        if (TripBus.appVisible) {
            runCatching {
                startActivity(Intent(this, SafetyCheckActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        countdownJob?.cancel()
        countdownJob = scope.launch {
            while (isActive && System.currentTimeMillis() < deadline) delay(250)
            if (isActive) TripBus.send(PanicEvent.CountdownExpired)
        }
    }

    private fun dismissSafetyCheck() {
        countdownJob?.cancel()
        TripBus.setCheck(0L, null)
        getSystemService(NotificationManager::class.java).cancel(Notifications.ID_CHECK)
        // Restart anomaly clocks so the same condition doesn't re-fire instantly.
        watcher?.resetAfterCheck(TripBus.lastFix.value)
    }

    // ───────────────────────── panic ─────────────────────────

    private fun startSilentPanic() {
        countdownJob?.cancel()
        val s = session ?: return
        TripBus.setCheck(0L, null)
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(Notifications.ID_CHECK) // cancelling is silent: no sound, no vibration

        holdWakeLock()

        // Timeout path: nobody answered, so no PIN flow is driving the UI. Show the dead screen.
        // (If the PIN pad is on screen it plays the shutdown itself when it sees SILENT_PANIC.)
        if (triggeredByExpiry && !TripBus.safetyCheckVisible && !TripBus.fakeShutdownVisible &&
            !prefs.disguiseAlarmCancelled
        ) {
            if (TripBus.appVisible) {
                runCatching {
                    startActivity(Intent(this, FakeShutdownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            } else {
                nm.notify(Notifications.ID_QUIET, Notifications.quietShutdownLauncher(this))
            }
        }
        panic.onEnterSilentPanic(s)
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = (getSystemService(PowerManager::class.java))
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "safeheaven:panic")
            .apply { acquire(6 * 60 * 60 * 1000L) }
    }

    private fun stopPanic() {
        panic.stopAll()
        val s = TripBus.session.value
        // Queued for the always-on guard, which retries until the server confirms: this service stops right after,
        // and a single attempt here could be cancelled or fail offline, leaving the alert open for havens and volunteers.
        if (s?.alertId != null) prefs.pendingResolves = prefs.pendingResolves + "${s.alertId}:${s.tripId}"
    }

    private fun markTrip(status: String) {
        val s = session ?: return
        scope.launch(Dispatchers.IO) {
            if (api.configured) runCatching { api.setTripStatus(s.tripId, status) }
        }
    }

    private fun sendArrived() {
        val s = session ?: return
        markTrip("arrived")
        SmsFallback.text(this, "Arrived safely", "${prefs.name.ifBlank { "Your contact" }} arrived safely (vehicle ${s.plate}).", null, null)
        TripBus.log("Arrived safely sent to contacts")
    }

    private suspend fun shutDown() {
        delay(1500) // let in-flight network calls from the last effects start
        runCatching { wakeLock?.release() }
        prefs.activeTripJson = null
        prefs.panicStateName = null
        TripBus.setSession(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Call only while an activity is visible (Android 14 microphone-FGS rule). */
        fun start(context: Context, session: TripSession) {
            Prefs.get(context).activeTripJson = session.toJson()
            context.startForegroundService(Intent(context, TripService::class.java))
        }

        /**
         * Testing tools: ends the trip from any state (even mid-alarm) without "arrived safely".
         * Also clears a saved trip whose service is gone. Returns false when there was no trip.
         */
        fun forceEnd(context: Context): Boolean {
            if (TripBus.state.value != PanicState.IDLE) {
                TripBus.send(PanicEvent.ForceEnded)
                return true
            }
            val prefs = Prefs.get(context)
            if (prefs.activeTripJson == null) return false
            prefs.activeTripJson = null
            prefs.panicStateName = null
            return true
        }

        /**
         * Testing tools: ends a normally running trip as arrived ("arrived safely" text), but only when the
         * latest GPS fix confirms she is at the destination. Null when no trip is running normally.
         */
        fun verifyArrival(): ArrivalCheck.Result? {
            if (TripBus.state.value != PanicState.TRIP_ACTIVE) return null
            val s = TripBus.session.value ?: return null
            val r = ArrivalCheck.verify(TripBus.lastFix.value, System.currentTimeMillis(), s.destination)
            if (r is ArrivalCheck.Result.Arrived) TripBus.send(PanicEvent.ArrivedAtDestination)
            return r
        }

        /** What [verifyArrival] decided, in her language. */
        fun arrivalMessage(ctx: Context, r: ArrivalCheck.Result?): String = when (r) {
            null -> ctx.getString(R.string.tools_arrive_not_active)
            is ArrivalCheck.Result.Arrived -> ctx.getString(R.string.arrive_ok, r.distanceM.toInt())
            is ArrivalCheck.Result.TooFar ->
                if (r.distanceM >= 1000) ctx.getString(R.string.arrive_far_km, r.distanceM / 1000)
                else ctx.getString(R.string.arrive_far_m, r.distanceM.toInt())
            is ArrivalCheck.Result.Inaccurate -> ctx.getString(R.string.arrive_inaccurate, r.accuracyM.toInt())
            ArrivalCheck.Result.NoFix -> ctx.getString(R.string.arrive_no_fix)
        }

        /** Brings a saved trip back after the app was killed or the phone rebooted. No-op without one. */
        fun resume(context: Context) {
            if (Prefs.get(context).activeTripJson == null) return
            runCatching { context.startForegroundService(Intent(context, TripService::class.java)) }
                .onFailure { TripBus.log("trip resume refused: ${it.message}") }
        }
    }
}
