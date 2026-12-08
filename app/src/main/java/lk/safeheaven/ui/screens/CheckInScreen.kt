package lk.safeheaven.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.core.PinVault
import lk.safeheaven.sos.CheckIn
import lk.safeheaven.sos.SosService
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.components.VerifySheet
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh
import java.text.DateFormat
import java.util.Date

private enum class CheckAction { STOP, EXTEND }

/** "Check on me in N minutes": walking home, a date, a late shift. Missing the check-in sends the SOS. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckInScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val deadline by CheckIn.deadline.collectAsState()
    val due by CheckIn.due.collectAsState()
    var minutes by remember { mutableIntStateOf(20) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var verify by remember { mutableStateOf<CheckAction?>(null) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.ci_title), stringResource(R.string.ci_sub), onBack)
        if (deadline <= 0) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ci_q), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(
                    stringResource(R.string.ci_body),
                    style = MaterialTheme.typography.bodySmall, color = Sh.Muted,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 20, 30, 60, 120).forEach { m ->
                        FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text(if (m < 60) stringResource(R.string.ci_minutes, m) else stringResource(R.string.ci_hours, m / 60)) })
                    }
                }
                PrimaryButton(stringResource(R.string.ci_start)) { CheckIn.start(ctx, minutes) }
            }
        } else {
            val left = if (due) (deadline + CheckIn.GRACE_MS - now) else (deadline - now)
            val s = (left / 1000).coerceAtLeast(0)
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(if (due) R.string.are_you_safe else R.string.ci_running),
                    style = MaterialTheme.typography.titleLarge, color = if (due) Sh.Rose else Sh.Mint,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
                Text(
                    "%d:%02d".format(s / 60, s % 60),
                    style = MaterialTheme.typography.displayLarge.copy(fontFamily = Outfit),
                    color = if (due) Sh.Rose else Sh.Bone, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
                Text(
                    if (due) stringResource(R.string.ci_confirm_now)
                    else stringResource(R.string.ci_by, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(deadline))),
                    style = MaterialTheme.typography.bodyMedium, color = Sh.Muted,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
            }
            PrimaryButton(stringResource(R.string.ci_stop)) { verify = CheckAction.STOP }
            GhostButton(stringResource(R.string.ci_more)) { verify = CheckAction.EXTEND }
            Caption(stringResource(R.string.ci_both_need))
        }
    }

    verify?.let { action ->
        VerifySheet(
            title = stringResource(if (action == CheckAction.STOP) R.string.ci_stop_q else R.string.ci_add_q),
            onResult = { m ->
                verify = null
                CheckIn.cancel(ctx)
                when {
                    // Duress PIN: looks like it worked, but the SOS goes out silently.
                    m == PinVault.Match.DURESS -> SosService.trigger(ctx, "check-in-duress", hidden = true)
                    action == CheckAction.EXTEND -> CheckIn.start(ctx, 10)
                }
                if (action == CheckAction.STOP) onBack()
            },
            onDismiss = { verify = null },
        )
    }
}
