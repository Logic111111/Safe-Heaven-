package lk.safeheaven.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.core.AnomalyReason
import lk.safeheaven.core.Geo
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.PanicEvent
import lk.safeheaven.core.PanicState
import lk.safeheaven.data.Prefs
import android.widget.Toast
import androidx.compose.material3.TextButton
import lk.safeheaven.trip.TripBus
import lk.safeheaven.trip.TripService
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.SafeMap
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.theme.Inter
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh

@Composable
fun TripActiveScreen(onClosed: () -> Unit) {
    val ctx = LocalContext.current
    val state by TripBus.state.collectAsState()
    val session by TripBus.session.collectAsState()
    val fix by TripBus.lastFix.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    // The service needs a moment to leave IDLE after start (or after being restored); only close once we've seen it active.
    var seenActive by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state != PanicState.IDLE) seenActive = true else if (seenActive) onClosed()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val s = session
        // Someone glancing at this screen must not learn that an alarm is running: states stay neutral.
        val shown = when (state) {
            PanicState.TRIP_ACTIVE -> stringResource(R.string.trip_in_progress)
            PanicState.SAFETY_CHECK -> stringResource(R.string.trip_checking)
            else -> stringResource(R.string.trip_syncing)
        }
        Text(shown, style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Outfit), color = Sh.Bone)
        SafeMap(
            Modifier.height(280.dp),
            route = s?.route.orEmpty(),
            me = fix?.let { LatLng(it.lat, it.lon) },
            destination = s?.destination,
        )
        if (s != null) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.trip_vehicle), style = MaterialTheme.typography.labelMedium, color = Sh.Muted)
                Text(s.plate, style = MaterialTheme.typography.headlineMedium, color = Sh.Bone)
                Text(stringResource(R.string.trip_going_to), style = MaterialTheme.typography.labelMedium, color = Sh.Muted)
                Text(
                    s.destinationLabel.ifBlank { "%.5f, %.5f".format(s.destination.lat, s.destination.lon) },
                    style = MaterialTheme.typography.bodyLarge, color = Sh.Bone,
                )
                val f = fix
                val remainM = f?.let { Geo.distanceM(it.lat, it.lon, s.destination.lat, s.destination.lon) }
                val elapsedS = (((f?.timeMs ?: now) - s.startMs) / 1000).coerceAtLeast(0)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(remainM?.let { stringResource(R.string.trip_km_left, it / 1000) } ?: stringResource(R.string.trip_locating), Sh.Lavender)
                    StatusPill(stringResource(R.string.trip_minutes, (elapsedS / 60).toInt()), Sh.Lavender)
                    StatusPill(stringResource(R.string.trip_eta, (s.etaSeconds / 60).toInt()), Sh.Lavender)
                }
                Text(
                    f?.let { stringResource(R.string.trip_gps, it.accuracyM) } ?: stringResource(R.string.trip_waiting_gps),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = Inter), color = Sh.Muted,
                )
            }
        }
        StatusPill(stringResource(R.string.trip_circle_texted), Sh.Mint)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(stringResource(R.string.trip_end), Modifier.weight(1f)) {
                if (state == PanicState.IDLE) {
                    // The trip service never came back (e.g. killed by the system): clear the saved trip.
                    Prefs.get(ctx).activeTripJson = null
                    Prefs.get(ctx).panicStateName = null
                    onClosed()
                } else {
                    TripBus.send(PanicEvent.TripCancelled)
                }
            }
            // Small on purpose: shows the wrong-route check-in on demand.
            OutlinedButton(
                onClick = { TripBus.send(PanicEvent.AnomalyDetected(AnomalyReason.OFF_ROUTE)) },
                enabled = state == PanicState.TRIP_ACTIVE,
                modifier = Modifier.heightIn(min = 50.dp),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, Sh.Outline),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Sh.Muted),
            ) {
                Icon(Icons.Rounded.Bolt, null, modifier = Modifier.padding(end = 4.dp))
                Text(stringResource(R.string.trip_test_alert), style = MaterialTheme.typography.labelMedium)
            }
        }
        // Demo only: unlike End trip, this also works during a check-in or an alarm.
        if (remember { Prefs.get(ctx).demoMode }) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    // A toast survives the screen closing when the arrival is accepted.
                    Toast.makeText(ctx, TripService.arrivalMessage(ctx, TripService.verifyArrival()), Toast.LENGTH_LONG).show()
                }, enabled = state == PanicState.TRIP_ACTIVE) {
                    Text(stringResource(R.string.trip_verify_arrival), color = Sh.Muted, style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { if (TripService.forceEnd(ctx) && state == PanicState.IDLE) onClosed() }) {
                    Text(stringResource(R.string.trip_force_end), color = Sh.Muted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
