package lk.safeheaven.sos

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import lk.safeheaven.trip.TripBus

/**
 * The server's "SOS nearby" push to volunteers. With the app in the background Android shows the push itself (the
 * nearby-SOS channel, no code here). With the app open this runs: one volunteer check with her current position
 * posts the usual detailed notification (distance, tap to see where).
 */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] != "sos_nearby") return
        TripBus.log("push: SOS nearby")
        // This callback may run for about 10 s; the check usually takes 1 to 2.
        runBlocking { withTimeoutOrNull(8_000) { runCatching { Volunteer.poll(this@PushService) } } }
    }

    /** A new token reaches the server with the next volunteer check (at most 3 minutes later). */
    override fun onNewToken(token: String) = Unit
}
