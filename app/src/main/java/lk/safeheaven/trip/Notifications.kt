package lk.safeheaven.trip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import lk.safeheaven.MainActivity
import lk.safeheaven.R
import lk.safeheaven.safety.FakeCallActivity
import lk.safeheaven.sos.Alarms
import lk.safeheaven.safety.FakeShutdownActivity
import lk.safeheaven.safety.SafetyCheckActivity

object Notifications {
    const val CH_SYNC = "sync"
    const val CH_CHECK = "check"
    const val CH_QUIET_FSI = "quiet_fsi"
    const val CH_CALL = "fake_call"
    const val ID_SYNC = 1001
    const val ID_CHECK = 1002
    const val ID_QUIET = 1003
    const val ID_SOS = 1004
    const val ID_BLACKBOX = 1005
    const val ID_BAND = 1006
    const val ID_CHECKIN = 1007
    const val ID_FAKECALL = 1008
    const val CH_HELP = "nearby_sos"
    const val ID_HELP = 1009
    /** MainActivity extra: the alert a volunteer tapped. */
    const val EXTRA_HELP = "help_alert"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_HELP, "Nearby SOS (volunteers)", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300, 200, 300)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SYNC, "Sync", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_SECRET
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CHECK, "Safety checks", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 250, 500, 250, 800)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CALL, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build(),
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 900, 700, 900, 700)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        // High importance (required for full-screen intents) but zero sound/vibration.
        nm.createNotificationChannel(
            NotificationChannel(CH_QUIET_FSI, "System", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            },
        )
    }

    /** "Are you safe?" when a check-in timer runs out; opens the app to confirm. */
    fun checkInDue(ctx: Context): Notification {
        val pi = PendingIntent.getActivity(
            ctx, 3, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_CHECK)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(ctx.getString(R.string.are_you_safe))
            .setContentText(ctx.getString(R.string.notif_checkin_text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .build()
    }

    /** Volunteers: another member's SOS is close by; opens the helper screen with her position. */
    fun nearbySos(ctx: Context, sos: lk.safeheaven.sos.NearbySos): Notification {
        val pi = PendingIntent.getActivity(
            ctx, sos.id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_HELP, sos.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_HELP)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(ctx.getString(R.string.vol_notif_title))
            .setContentText(ctx.getString(R.string.vol_notif_text, sos.distanceM))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 60 * 60 * 1000L)
            .build()
    }

    /** Rings like a real incoming call until she opens it (FLAG_INSISTENT repeats the ringtone). */
    fun fakeCall(ctx: Context, name: String): Notification {
        val pi = PendingIntent.getActivity(
            ctx, 4, Intent(ctx, FakeCallActivity::class.java).putExtra(Alarms.EXTRA_NAME, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_CALL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(name)
            .setContentText(ctx.getString(R.string.fc_incoming))
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setTimeoutAfter(45_000)
            .setAutoCancel(true)
            .build()
            .apply { flags = flags or Notification.FLAG_INSISTENT }
    }

    /**
     * Trip progress in the notification shade: distance and arrival time, the next turn, a progress bar and the
     * route picture. The sync channel keeps it silent and off the lock screen.
     */
    fun tripProgress(ctx: Context, title: String, text: String, done: Double, sketch: android.graphics.Bitmap): Notification {
        val pi = PendingIntent.getActivity(
            ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_SYNC)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setLargeIcon(sketch)
            .setStyle(Notification.BigPictureStyle().bigPicture(sketch).bigLargeIcon(null as android.graphics.Bitmap?).setSummaryText(text))
            .setProgress(1000, (done * 1000).toInt(), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setContentIntent(pi)
            .build()
    }

    /** Bland, constant foreground notification (SOS guard, and a trip until its first GPS fix). */
    fun sync(ctx: Context): Notification =
        Notification.Builder(ctx, CH_SYNC)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(ctx.getString(R.string.sync_title))
            .setContentText(ctx.getString(R.string.sync_text))
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()

    fun safetyCheck(ctx: Context): Notification {
        val pi = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, SafetyCheckActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_CHECK)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(ctx.getString(R.string.notif_check_title))
            .setContentText(ctx.getString(R.string.notif_check_text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setTimeoutAfter(35_000)
            .build()
    }

    /** Silent full-screen launcher for the fake shutdown when no app window is on screen. */
    fun quietShutdownLauncher(ctx: Context): Notification {
        val pi = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, FakeShutdownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_QUIET_FSI)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(ctx.getString(R.string.sync_title))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setTimeoutAfter(3_000)
            .setFullScreenIntent(pi, true)
            .build()
    }

    fun canUseFullScreenIntent(ctx: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 34) return true
        return ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }

    /** Android 14+: USE_FULL_SCREEN_INTENT is a special access the user must grant in Settings. */
    fun fullScreenIntentSettings(ctx: Context): Intent =
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        }
}
