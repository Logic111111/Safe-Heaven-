package lk.safeheaven.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lk.safeheaven.R
import lk.safeheaven.core.Fix
import lk.safeheaven.core.LatLng
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.Emergency
import lk.safeheaven.sos.Volunteer
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.SafeMap
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.theme.Sh

/** Volunteer view of a member's SOS nearby: where she is, "I'm on my way", directions and 119. */
@Composable
fun HelperScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus by Volunteer.focus.collectAsState()
    val nearby by Volunteer.nearby.collectAsState()
    val sos = nearby.firstOrNull { it.id == focus } ?: nearby.firstOrNull()
    var mine by remember { mutableStateOf<Fix?>(null) }
    var answered by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    // Follow her more closely while this screen is open; the guard keeps polling slowly in the background.
    LaunchedEffect(Unit) {
        while (true) {
            mine = LocationHub.rough(ctx)
            if (Prefs.get(ctx).volunteer) runCatching { Volunteer.poll(ctx) }
            delay(10_000)
        }
    }
    // Cleared on leave, so tapping the same notification again reopens this screen.
    DisposableEffect(Unit) { onDispose { Volunteer.focus.value = null } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.vol_help_title), stringResource(R.string.vol_help_sub), onBack = onBack)
        if (sos == null) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vol_closed), style = MaterialTheme.typography.bodyLarge, color = Sh.Bone)
            }
        } else {
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                // Rose dot = her latest position, lavender dot = this volunteer.
                SafeMap(Modifier.fillMaxSize(), me = LatLng(sos.lat, sos.lon), destination = mine?.let { LatLng(it.lat, it.lon) })
            }
            Caption(stringResource(R.string.vol_map_key))
            if (!sos.exact) Caption(stringResource(R.string.vol_rough), Sh.Gold)
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vol_distance, sos.distanceM), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(stringResource(R.string.vol_safety), style = MaterialTheme.typography.bodySmall, color = Sh.Gold)
            }
            val done = answered == sos.id || sos.exact
            PrimaryButton(stringResource(if (done) R.string.vol_on_way_sent else R.string.vol_on_way), Modifier.fillMaxWidth(), enabled = !done && !busy) {
                busy = true
                scope.launch {
                    val ok = Volunteer.respond(ctx, sos)
                    if (ok) answered = sos.id
                    failed = !ok
                    busy = false
                }
            }
            if (failed) Text(stringResource(R.string.vol_on_way_failed), style = MaterialTheme.typography.bodySmall, color = Sh.Danger)
            GhostButton(stringResource(R.string.vol_directions), Modifier.fillMaxWidth()) {
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${sos.lat},${sos.lon}?q=${sos.lat},${sos.lon}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            GhostButton(stringResource(R.string.call_police, Emergency.POLICE), Modifier.fillMaxWidth()) { Emergency.call(ctx, Emergency.POLICE) }
        }
    }
}
