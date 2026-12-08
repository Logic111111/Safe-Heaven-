package lk.safeheaven.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import lk.safeheaven.R
import lk.safeheaven.blackbox.CloudCopy
import lk.safeheaven.core.PinVault
import lk.safeheaven.net.ApiException
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.components.VerifySheet
import lk.safeheaven.ui.theme.Inter
import lk.safeheaven.ui.theme.Sh
import java.text.DateFormat
import java.util.Date

/**
 * Cloud copy: her evidence as the cloud holds it, downloaded to Downloads/SafeHeaven, plus the recovery code
 * for a new phone. Opens only after her fingerprint or Real PIN; the Duress PIN opens an empty screen.
 */
@Composable
fun CloudScreen(onBack: () -> Unit) {
    var access by remember { mutableStateOf<PinVault.Match?>(null) }
    if (access == null) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ScreenHeader(stringResource(R.string.cloud_title), stringResource(R.string.cloud_sub), onBack)
        }
        VerifySheet(stringResource(R.string.cloud_unlock), onResult = { access = it }, onDismiss = onBack)
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.cloud_title), stringResource(R.string.cloud_sub), onBack)
        // Someone forcing the Duress PIN sees an account with nothing in the cloud.
        if (access == PinVault.Match.DURESS) {
            Caption(stringResource(R.string.cloud_none))
        } else {
            DownloadCard()
            RecoveryCard()
        }
    }
}

@Composable
private fun DownloadCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CloudCopy.Result?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(Icons.Rounded.CloudDownload, Sh.Mint)
            Text(stringResource(R.string.cloud_intro), style = MaterialTheme.typography.bodySmall, color = Sh.Muted, modifier = Modifier.weight(1f))
        }
        PrimaryButton(stringResource(if (busy) R.string.cloud_getting else R.string.cloud_get), enabled = !busy) {
            busy = true
            scope.launch {
                runCatching { CloudCopy.download(ctx.applicationContext) }
                    .onSuccess { result = it; note = ctx.getString(R.string.cloud_done, it.saved, it.mismatched) }
                    .onFailure { note = ctx.getString(R.string.cloud_failed, it.message.orEmpty()) }
                busy = false
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Sh.Mint) }
    }
    result?.let { r ->
        if (r.cases.isEmpty()) Caption(stringResource(R.string.cloud_none))
        r.cases.forEach { c ->
            GlassCard(Modifier.fillMaxWidth()) {
                Text(cloudCaseLabel(c.label), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(stringResource(R.string.vault_case_line, fmt.format(Date(c.startedMs)), c.total), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
                StatusPill(stringResource(R.string.cloud_matched, c.saved, c.total), if (c.saved == c.total) Sh.Mint else Sh.Gold)
            }
        }
    }
}

/** Recovery code: make one to keep safely, or enter the old phone's code to get its evidence and circle. */
@Composable
private fun RecoveryCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.rec_title), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Text(stringResource(R.string.rec_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        code?.let { c ->
            Text(c, style = MaterialTheme.typography.titleLarge.copy(fontFamily = Inter), color = Sh.Rose)
            Text(stringResource(R.string.rec_shown), style = MaterialTheme.typography.bodySmall, color = Sh.Gold)
            GhostButton(stringResource(R.string.rec_copy)) {
                ctx.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("Safe Heaven recovery code", c))
            }
        }
        GhostButton(stringResource(R.string.rec_make), enabled = !busy) {
            busy = true
            scope.launch {
                runCatching { SupabaseApi.get(ctx).run { ensureRegistered(); newRecoveryCode() } }
                    .onSuccess { code = it; note = null }
                    .onFailure { note = ctx.getString(R.string.rec_failed, it.message.orEmpty()) }
                busy = false
            }
        }
        OutlinedTextField(
            entered, { entered = it.uppercase() }, label = { Text(stringResource(R.string.rec_enter)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        GhostButton(stringResource(R.string.rec_use), enabled = !busy && entered.count(Char::isLetterOrDigit) >= 20) {
            busy = true
            scope.launch {
                note = runCatching { CloudCopy.download(ctx.applicationContext, entered) }.fold(
                    { ctx.getString(R.string.rec_done, it.saved, it.contacts) },
                    { if ((it as? ApiException)?.code == 404) ctx.getString(R.string.rec_wrong) else ctx.getString(R.string.rec_failed, it.message.orEmpty()) },
                )
                busy = false
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Sh.Mint) }
    }
}

/** Case labels are kept in English; show them in her language. */
@Composable
private fun cloudCaseLabel(label: String): String = when (label) {
    "Black Box recording" -> stringResource(R.string.case_black_box)
    "SOS recording" -> stringResource(R.string.case_sos)
    "Taxi photo" -> stringResource(R.string.case_taxi)
    "Added from phone" -> stringResource(R.string.case_added)
    "Trip alarm" -> stringResource(R.string.case_trip)
    else -> label
}
