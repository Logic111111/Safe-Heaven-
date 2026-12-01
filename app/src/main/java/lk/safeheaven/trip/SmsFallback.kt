package lk.safeheaven.trip

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SmsManager
import lk.safeheaven.BuildConfig
import lk.safeheaven.data.AlertLog
import lk.safeheaven.data.Prefs
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Texts every trusted contact straight from this phone's SIM (no server or SMS gateway needed) and
 * records each contact's result in [AlertLog] via [SmsSentReceiver].
 */
object SmsFallback {
    private val requestCodes = AtomicInteger((System.currentTimeMillis() and 0xFFFFFF).toInt())

    /** Live tracking page for contacts, when a site is configured (TRACK_URL in local.properties). */
    fun trackLink(alertId: String): String? =
        BuildConfig.TRACK_URL.trimEnd('/').takeIf { it.startsWith("https://") }?.let { "$it/track.html?a=$alertId" }

    fun mapLink(lat: Double, lon: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lon)

    /** Logs the alert as [kind], texts [body] to all contacts and returns the log entry id. */
    fun text(context: Context, kind: String, body: String, lat: Double?, lon: Double?): String {
        val contacts = Prefs.get(context).contacts
        val id = AlertLog.add(context, kind, lat, lon, contacts)
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            contacts.forEach { AlertLog.setContact(context, id, it.phone, "Failed: SMS permission off") }
            TripBus.log("SMS skipped: SEND_SMS not granted")
            return id
        }
        val sms = if (android.os.Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        }
        for (c in contacts) {
            runCatching {
                val parts = sms.divideMessage(body)
                val sent = PendingIntent.getBroadcast(
                    context, requestCodes.incrementAndGet(),
                    Intent(context, SmsSentReceiver::class.java)
                        .putExtra(SmsSentReceiver.EXTRA_LOG, id).putExtra(SmsSentReceiver.EXTRA_PHONE, c.phone),
                    PendingIntent.FLAG_IMMUTABLE,
                )
                sms.sendMultipartTextMessage(c.phone, null, parts, ArrayList(List(parts.size) { sent }), null)
                TripBus.log("SMS queued to ${c.name}")
            }.onFailure {
                AlertLog.setContact(context, id, c.phone, "Failed: ${it.message ?: "couldn't send"}")
                TripBus.log("SMS to ${c.name} failed: ${it.message}")
            }
        }
        return id
    }
}
