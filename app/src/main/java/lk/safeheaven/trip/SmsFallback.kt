package lk.safeheaven.trip

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import lk.safeheaven.BuildConfig
import lk.safeheaven.core.Fix
import lk.safeheaven.core.SmsRetry
import kotlin.math.roundToInt
import lk.safeheaven.data.AlertLog
import lk.safeheaven.data.Prefs
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Texts every trusted contact straight from this phone's SIM (no internet, server or SMS gateway needed)
 * and records each contact's result in [AlertLog] via [SmsSentReceiver]: sent, delivered, or failed.
 * Failed texts are sent again by [retryDue] when signal comes back.
 */
object SmsFallback {
    private val requestCodes = AtomicInteger((System.currentTimeMillis() and 0xFFFFFF).toInt())

    /** Live tracking page for contacts, when a site is configured (TRACK_URL in local.properties). */
    fun trackLink(alertId: String): String? =
        BuildConfig.TRACK_URL.trimEnd('/').takeIf { it.startsWith("https://") }?.let { "$it/track.html?a=$alertId" }

    fun mapLink(lat: Double, lon: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lon)

    /** " Map (±6 m): <link>", or "" without a position: contacts see how exact the position is. */
    fun mapText(f: Fix?, label: String = "Map"): String =
        if (f == null) "" else " $label (±${f.accuracyM.roundToInt().coerceAtLeast(1)} m): ${mapLink(f.lat, f.lon)}"

    /**
     * Alert texts go out at once with whatever position the phone has. If that was missing or vaguer than
     * 10 m, this texts the circle again as soon as GPS reaches 5 m, or with the sharpest fix of the next 90 s
     * when it is clearly better.
     */
    fun preciseFollowUp(context: Context, scope: CoroutineScope, who: String, first: Fix?, fixes: Flow<Fix?>) {
        if (first != null && first.accuracyM <= 10f) return
        scope.launch {
            val best = LocationHub.precise(fixes, targetM = 5f, maxWaitMs = 90_000) ?: return@launch
            if (first != null && best.accuracyM > first.accuracyM - 5f) return@launch
            text(context, "Exact location", "$who's exact location now.${mapText(best)}", best.lat, best.lon)
        }
    }

    /** Logs the alert as [kind], texts [body] to all contacts and returns the log entry id. */
    fun text(context: Context, kind: String, body: String, lat: Double?, lon: Double?): String =
        textTo(context, kind, Prefs.get(context).contacts, body, lat, lon)

    /** Same as [text] for other recipients (the SMS gateway), with the same log and retries. */
    fun textTo(context: Context, kind: String, contacts: List<lk.safeheaven.data.Contact>, body: String, lat: Double?, lon: Double?): String {
        val id = AlertLog.add(context, kind, lat, lon, contacts, body)
        contacts.forEach { send(context, id, it.name, it.phone, body) }
        return id
    }

    /**
     * Sends again every text that failed (no signal, radio off, or no answer from the radio) once its
     * retry gap has passed. Called every 30 s by the always-on guard, so texts go out as soon as the
     * phone has signal again, even with the app closed.
     */
    /** [signalBack]: mobile signal just returned, so failed texts go now instead of after their backoff. */
    fun retryDue(context: Context, signalBack: Boolean = false) {
        val now = System.currentTimeMillis()
        for (e in AlertLog.entries.value) {
            val body = e.body ?: continue
            for (c in e.contacts) {
                val failed = c.status.startsWith("Failed")
                if (!SmsRetry.due(failed, c.status == AlertLog.SENDING, c.attempts, c.lastTryMs, e.timeMs, now, signalBack)) continue
                TripBus.log("SMS retry ${c.attempts + 1} to ${c.name} (${e.kind})")
                AlertLog.markSending(context, e.id, c.phone)
                send(context, e.id, c.name, c.phone, body)
            }
        }
    }

    private fun send(context: Context, logId: String, name: String, phone: String, body: String) {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            AlertLog.setContact(context, logId, phone, "Failed: SMS permission off")
            TripBus.log("SMS skipped: SEND_SMS not granted")
            return
        }
        runCatching {
            val sms = smsManager(context)
            val parts = sms.divideMessage(body)
            val sent = PendingIntent.getBroadcast(
                context, requestCodes.incrementAndGet(), report(context, logId, phone, SmsSentReceiver.SENT),
                PendingIntent.FLAG_IMMUTABLE,
            )
            // Mutable so the radio can attach the carrier's status report (the "pdu" extra).
            val delivered = PendingIntent.getBroadcast(
                context, requestCodes.incrementAndGet(), report(context, logId, phone, SmsSentReceiver.DELIVERED),
                PendingIntent.FLAG_MUTABLE,
            )
            sms.sendMultipartTextMessage(
                phone, null, parts, ArrayList(List(parts.size) { sent }), ArrayList(List(parts.size) { delivered }),
            )
            TripBus.log("SMS queued to $name (${parts.size} part(s))")
        }.onFailure {
            AlertLog.setContact(context, logId, phone, "Failed: ${it.message ?: "couldn't send"}")
            TripBus.log("SMS to $name failed: ${it.message}")
        }
    }

    private fun report(context: Context, logId: String, phone: String, what: String) =
        Intent(context, SmsSentReceiver::class.java).setAction(what)
            .putExtra(SmsSentReceiver.EXTRA_LOG, logId).putExtra(SmsSentReceiver.EXTRA_PHONE, phone)

    /**
     * The SIM to text from. On dual-SIM phones set to "ask every time" there is no default SMS SIM, and a
     * background text to the system default would fail, so fall back to the default data SIM, then the first
     * active SIM.
     */
    private fun smsManager(context: Context): SmsManager {
        val invalid = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        val subId = SmsManager.getDefaultSmsSubscriptionId().takeIf { it != invalid }
            ?: SubscriptionManager.getDefaultSubscriptionId().takeIf { it != invalid }
            ?: firstActiveSim(context)
        return if (Build.VERSION.SDK_INT >= 31) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subId != null) base.createForSubscriptionId(subId) else base
        } else {
            @Suppress("DEPRECATION")
            if (subId != null) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }
    }

    @SuppressLint("MissingPermission") // checked just below; without it Android will not list the SIMs
    private fun firstActiveSim(context: Context): Int? {
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId
        }.getOrNull()
    }
}
