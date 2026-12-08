package lk.safeheaven.trip

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SmsMessage
import lk.safeheaven.data.AlertLog

/**
 * Receives the radio's result for each SMS part ([SENT]) and the carrier's delivery report ([DELIVERED]),
 * and updates that contact in [AlertLog]. A failure is picked up again by [SmsFallback.retryDue].
 */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_LOG) ?: return
        val phone = intent.getStringExtra(EXTRA_PHONE) ?: return
        if (intent.action == DELIVERED) {
            // TP-Status below 0x20 means the text reached the phone; anything else is pending or failed.
            val pdu = intent.getByteArrayExtra("pdu") ?: return
            val status = runCatching { SmsMessage.createFromPdu(pdu, intent.getStringExtra("format"))?.status }.getOrNull() ?: return
            if (status in 0 until 0x20) AlertLog.setContact(context, id, phone, AlertLog.DELIVERED)
            return
        }
        val status = when (resultCode) {
            Activity.RESULT_OK -> AlertLog.SENT
            SmsManager.RESULT_ERROR_NO_SERVICE -> "Failed: no mobile signal"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "Failed: mobile radio off (airplane mode?)"
            else -> "Failed (code $resultCode)"
        }
        AlertLog.setContact(context, id, phone, status)
        if (status != AlertLog.SENT) TripBus.log("SMS to $phone failed ($status); will retry")
    }

    companion object {
        const val SENT = "lk.safeheaven.SMS_SENT"
        const val DELIVERED = "lk.safeheaven.SMS_DELIVERED"
        const val EXTRA_LOG = "log_id"
        const val EXTRA_PHONE = "phone"
    }
}
