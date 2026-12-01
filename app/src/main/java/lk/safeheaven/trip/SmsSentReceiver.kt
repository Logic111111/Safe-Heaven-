package lk.safeheaven.trip

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import lk.safeheaven.data.AlertLog

/** Receives the radio's "sent" result for each SMS part and updates that contact in [AlertLog]. */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_LOG) ?: return
        val phone = intent.getStringExtra(EXTRA_PHONE) ?: return
        val status = when (resultCode) {
            Activity.RESULT_OK -> AlertLog.SENT
            SmsManager.RESULT_ERROR_NO_SERVICE -> "Failed: no mobile signal"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "Failed: mobile radio off (airplane mode?)"
            else -> "Failed (code $resultCode)"
        }
        AlertLog.setContact(context, id, phone, status)
    }

    companion object {
        const val EXTRA_LOG = "log_id"
        const val EXTRA_PHONE = "phone"
    }
}
