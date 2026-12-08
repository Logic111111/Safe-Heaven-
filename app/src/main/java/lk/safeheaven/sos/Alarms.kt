package lk.safeheaven.sos

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import lk.safeheaven.MainActivity
import lk.safeheaven.data.Prefs
import lk.safeheaven.safety.FakeCallActivity
import lk.safeheaven.trip.Notifications
import lk.safeheaven.trip.TripBus

/** Exact alarms that still fire in Doze, with the phone locked in a bag. */
object Alarms {
    const val CHECK_IN_DUE = "lk.safeheaven.CHECK_IN_DUE"
    const val CHECK_IN_EXPIRE = "lk.safeheaven.CHECK_IN_EXPIRE"
    const val FAKE_CALL = "lk.safeheaven.FAKE_CALL"
    const val EXTRA_NAME = "name"

    private fun pending(ctx: Context, action: String, name: String? = null) = PendingIntent.getBroadcast(
        ctx, action.hashCode(),
        Intent(ctx, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_NAME, name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun set(ctx: Context, action: String, atMs: Long, name: String? = null) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, action, name)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            // Alarm-clock alarms are never deferred by Doze and may start the SOS service from the background.
            val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }

    fun cancel(ctx: Context, action: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, action))
    }
}

/**
 * Check-in timer: "check on me in N minutes". At the deadline she has [GRACE_MS] to confirm she is safe
 * (fingerprint or PIN); otherwise the SOS goes out by itself.
 */
object CheckIn {
    const val GRACE_MS = 120_000L
    private val _deadline = MutableStateFlow(0L)
    private val _due = MutableStateFlow(false)

    /** Epoch ms of the deadline, 0 when no timer runs. */
    val deadline: StateFlow<Long> = _deadline
    /** True once the deadline passed and she has not confirmed yet. */
    val due: StateFlow<Boolean> = _due

    val active: Boolean get() = _deadline.value > 0

    fun start(ctx: Context, minutes: Int) = setDeadline(ctx, System.currentTimeMillis() + minutes * 60_000L)

    /** Adds time from now (when overdue) or from the current deadline. */
    fun extend(ctx: Context, minutes: Int) =
        setDeadline(ctx, maxOf(System.currentTimeMillis(), _deadline.value) + minutes * 60_000L)

    /** She confirmed she is safe. */
    fun cancel(ctx: Context) {
        Alarms.cancel(ctx, Alarms.CHECK_IN_DUE)
        Alarms.cancel(ctx, Alarms.CHECK_IN_EXPIRE)
        ctx.getSystemService(NotificationManager::class.java).cancel(Notifications.ID_CHECKIN)
        save(ctx, 0L, false)
    }

    /** App start / reboot: alarms do not survive a reboot, so re-arm them (or fire what was missed). */
    fun restore(ctx: Context) {
        val p = Prefs.get(ctx)
        _deadline.value = p.checkInDeadline
        _due.value = p.checkInDue
        val d = p.checkInDeadline
        if (d <= 0) return
        val now = System.currentTimeMillis()
        when {
            now >= d + GRACE_MS -> expire(ctx)
            now >= d -> { if (!p.checkInDue) due(ctx) else Alarms.set(ctx, Alarms.CHECK_IN_EXPIRE, d + GRACE_MS) }
            else -> Alarms.set(ctx, Alarms.CHECK_IN_DUE, d)
        }
    }

    private fun setDeadline(ctx: Context, at: Long) {
        Alarms.cancel(ctx, Alarms.CHECK_IN_EXPIRE)
        ctx.getSystemService(NotificationManager::class.java).cancel(Notifications.ID_CHECKIN)
        save(ctx, at, false)
        Alarms.set(ctx, Alarms.CHECK_IN_DUE, at)
    }

    internal fun due(ctx: Context) {
        val p = Prefs.get(ctx)
        if (p.checkInDeadline <= 0) return
        save(ctx, p.checkInDeadline, true)
        ctx.getSystemService(NotificationManager::class.java).notify(Notifications.ID_CHECKIN, Notifications.checkInDue(ctx))
        Alarms.set(ctx, Alarms.CHECK_IN_EXPIRE, System.currentTimeMillis() + GRACE_MS)
    }

    internal fun expire(ctx: Context) {
        val p = Prefs.get(ctx)
        if (p.checkInDeadline <= 0 || !p.checkInDue && System.currentTimeMillis() < p.checkInDeadline + GRACE_MS) return
        TripBus.log("check-in missed: sending SOS")
        cancel(ctx)
        runCatching { SosService.trigger(ctx, "check-in") }
    }

    private fun save(ctx: Context, deadline: Long, due: Boolean) {
        val p = Prefs.get(ctx)
        p.checkInDeadline = deadline
        p.checkInDue = due
        _deadline.value = deadline
        _due.value = due
    }
}

object FakeCall {
    /** Rings after [delaySec] seconds (0 = now) with [name] as the caller. */
    fun schedule(ctx: Context, name: String, delaySec: Int) {
        if (delaySec <= 0) ring(ctx, name)
        else Alarms.set(ctx, Alarms.FAKE_CALL, System.currentTimeMillis() + delaySec * 1000L, name)
    }

    internal fun ring(ctx: Context, name: String) {
        val open = Intent(ctx, FakeCallActivity::class.java).putExtra(Alarms.EXTRA_NAME, name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        // App on screen: open straight away. Otherwise a full-screen ringing notification opens it.
        if (TripBus.appVisible) runCatching { ctx.startActivity(open) }.onSuccess { return }
        ctx.getSystemService(NotificationManager::class.java).notify(Notifications.ID_FAKECALL, Notifications.fakeCall(ctx, name))
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Alarms.CHECK_IN_DUE -> CheckIn.due(context)
            Alarms.CHECK_IN_EXPIRE -> CheckIn.expire(context)
            Alarms.FAKE_CALL -> FakeCall.ring(context, intent.getStringExtra(Alarms.EXTRA_NAME) ?: "Amma")
        }
    }
}
