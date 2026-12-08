package lk.safeheaven.mesh

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import lk.safeheaven.band.BandService
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.SosService
import lk.safeheaven.trip.TripService

/** Re-arms the relay scanner and the wristband link after a reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs.get(context)
        if (prefs.onboarded) {
            MeshScanner(context).start()
            SosService.guard(context) // power-button SOS, and resumes an SOS that was active before the reboot
            TripService.resume(context)
        }
        if (prefs.bandAddress != null) runCatching { BandService.start(context) }
    }
}
