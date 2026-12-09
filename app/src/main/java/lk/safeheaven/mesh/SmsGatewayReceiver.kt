package lk.safeheaven.mesh

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import lk.safeheaven.core.MeshPacket
import lk.safeheaven.core.SmsRelayCode
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.TripBus

/**
 * SMS gateway: on a phone switched to gateway mode, every incoming text carrying a Safe Heaven SOS code
 * (sent by a member with mobile signal but no internet) is forwarded to the server over this phone's
 * internet, exactly like a Bluetooth relay. The server checks each packet's HMAC, so a forged text does
 * nothing. Packets that cannot be uploaded yet are held and retried by the guard.
 */
class SmsGatewayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!Prefs.get(context).smsGateway) return
        val text = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent)?.joinToString("") { it.messageBody.orEmpty() } }
            .getOrNull() ?: return
        val packets = SmsRelayCode.decode(text)
        if (packets.isEmpty()) return
        val api = SupabaseApi.get(context)
        val pending = goAsync()
        scope.launch {
            try {
                for (p in packets) {
                    val header = MeshPacket.parseHeader(p) ?: continue
                    TripBus.log("gateway: SOS text from sender ${header.senderId}")
                    val sent = api.configured && api.hasNetwork() &&
                        runCatching { api.meshRelay(p, timeoutMs = 15_000, via = "sms") }
                            .onFailure { TripBus.log("gateway upload failed: ${it.message}") }.isSuccess
                    if (!sent) MeshScanReceiver.keep(p)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
