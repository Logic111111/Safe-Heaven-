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
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.ui.graphics.vector.ImageVector
import lk.safeheaven.core.Maneuver
import lk.safeheaven.core.Navigator
import lk.safeheaven.core.RouteProgress
import lk.safeheaven.safety.RouteMatcher
import lk.safeheaven.trip.NavDisplay
import lk.safeheaven.ui.components.IconBadge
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
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.PanicEvent
import lk.safeheaven.core.PanicState
import lk.safeheaven.core.PanicStateMachine
import lk.safeheaven.data.Prefs
import android.widget.Toast
import androidx.compose.material3.TextButton
import lk.safeheaven.trip.TripBus
import lk.safeheaven.trip.TripService
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.SafeMap
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.components.VerifySheet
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
    var verifying by remember { mutableStateOf(false) }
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
        val here = fix?.let { LatLng(it.lat, it.lon) }
        val nav = remember(s, here) { if (s != null && here != null) Navigator.progress(s.route, here, s.maneuvers) else null }
        if (s != null) NavPanel(nav, s.etaSeconds)
        // Live navigator: the map follows her along the planned route.
        SafeMap(
            Modifier.height(320.dp),
            route = s?.route.orEmpty(),
            me = here,
            meAccuracyM = fix?.accuracyM,
            destination = s?.destination,
            follow = true,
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
                val elapsedS = (((f?.timeMs ?: now) - s.startMs) / 1000).coerceAtLeast(0)
                StatusPill(stringResource(R.string.trip_minutes, (elapsedS / 60).toInt()), Sh.Lavender)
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
                } else if (state == PanicState.TRIP_ACTIVE) {
                    TripBus.send(PanicEvent.TripCancelled)
                } else {
                    verifying = true // a check or an alarm is running: only her PIN may end it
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

    if (verifying) {
        VerifySheet(
            title = stringResource(R.string.trip_end),
            onResult = { m ->
                verifying = false
                PanicStateMachine.endTripEvents(TripBus.state.value, m).forEach(TripBus::send)
                // Duress PIN: looks exactly like ending the trip, but the alarm keeps running silently.
                onClosed()
            },
            onDismiss = { verifying = false },
        )
    }
}

/** Next turn in large type, then distance to go, arrival time and minutes left. */
@Composable
private fun NavPanel(nav: RouteProgress?, plannedSeconds: Long) {
    val ctx = LocalContext.current
    GlassCard(Modifier.fillMaxWidth()) {
        if (nav == null) {
            Text(stringResource(R.string.trip_waiting_gps), style = MaterialTheme.typography.bodyLarge, color = Sh.Muted)
            return@GlassCard
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(turnIcon(nav.next), Sh.Rose, 56)
            Column(Modifier.weight(1f)) {
                Text(NavDisplay.instruction(ctx, nav.next), style = MaterialTheme.typography.titleLarge, color = Sh.Bone)
                nav.toNextM?.let { Text(NavDisplay.distance(ctx, it), style = MaterialTheme.typography.headlineMedium, color = Sh.Rose) }
            }
        }
        val left = Navigator.etaSeconds(nav, plannedSeconds)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat(NavDisplay.distance(ctx, nav.remainingM), stringResource(R.string.nav_to_go))
            Stat(NavDisplay.arrivalClock(ctx, left), stringResource(R.string.nav_arrival))
            Stat(((left + 59) / 60).toString(), stringResource(R.string.nav_min_left))
        }
        if (nav.offRouteM > RouteMatcher.TOLERANCE_M) {
            Text(stringResource(R.string.nav_off_route), style = MaterialTheme.typography.bodyMedium, color = Sh.Gold)
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium, color = Sh.Bone)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Sh.Muted)
    }
}

/** Sri Lanka drives on the left: U-turns go right, roundabouts clockwise. */
private fun turnIcon(m: Maneuver?): ImageVector = when {
    m == null -> Icons.Rounded.Navigation
    m.type == "arrive" -> Icons.Rounded.Flag
    m.type == "roundabout" || m.type == "rotary" -> Icons.Rounded.RoundaboutLeft
    m.modifier == "uturn" -> Icons.Rounded.UTurnRight
    m.modifier == "sharp left" -> Icons.Rounded.TurnSharpLeft
    m.modifier == "sharp right" -> Icons.Rounded.TurnSharpRight
    m.modifier == "slight left" -> Icons.Rounded.TurnSlightLeft
    m.modifier == "slight right" -> Icons.Rounded.TurnSlightRight
    m.modifier == "left" -> Icons.Rounded.TurnLeft
    m.modifier == "right" -> Icons.Rounded.TurnRight
    else -> Icons.Rounded.Straight
}
