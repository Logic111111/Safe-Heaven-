package lk.safeheaven.ui.screens

import android.widget.Toast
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.FakeCall
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.theme.Sh

/** Sets up a fake incoming call: a polite excuse to leave an uncomfortable situation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FakeCallScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Prefs.get(ctx).contacts.firstOrNull()?.name?.substringBefore(' ') ?: ctx.getString(R.string.fc_default_name)) }
    var delaySec by remember { mutableIntStateOf(10) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.fake_call), stringResource(R.string.fc_sub), onBack)
        GlassCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                name, { name = it.take(30) }, label = { Text(stringResource(R.string.fc_who)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sh.Rose, unfocusedBorderColor = Sh.Outline, focusedLabelColor = Sh.Rose),
            )
            Text(stringResource(R.string.fc_ring_in), style = MaterialTheme.typography.labelLarge, color = Sh.Bone)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0 to stringResource(R.string.fc_now), 10 to stringResource(R.string.fc_seconds, 10), 30 to stringResource(R.string.fc_seconds, 30),
                    60 to stringResource(R.string.ci_minutes, 1), 300 to stringResource(R.string.ci_minutes, 5),
                ).forEach { (sec, label) ->
                    FilterChip(selected = delaySec == sec, onClick = { delaySec = sec }, label = { Text(label) })
                }
            }
            PrimaryButton(stringResource(R.string.fc_schedule), enabled = name.isNotBlank()) {
                FakeCall.schedule(ctx, name.trim(), delaySec)
                if (delaySec > 0) {
                    Toast.makeText(
                        ctx,
                        ctx.getString(R.string.fc_toast, if (delaySec < 60) ctx.getString(R.string.fc_seconds, delaySec) else ctx.getString(R.string.ci_minutes, delaySec / 60)),
                        Toast.LENGTH_LONG,
                    ).show()
                    onBack()
                }
            }
        }
        Caption(stringResource(R.string.fc_caption))
    }
}
