package lk.safeheaven.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.util.Base64
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.blackbox.EvidenceStore
import lk.safeheaven.core.ReceiptSignature
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.theme.Inter
import lk.safeheaven.ui.theme.Sh
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/** Everything she has captured: what reached the cloud, and a local re-check that nothing was altered. */
@Composable
fun VaultScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var uploading by remember { mutableStateOf(false) }
    val cases = remember(refresh) { EvidenceStore.cases(ctx) }
    // Pinned on first fetch: later receipts must verify against the same server key.
    val receiptKey by produceState<ByteArray?>(null) {
        val prefs = Prefs.get(ctx)
        value = (prefs.receiptKey ?: runCatching { SupabaseApi.get(ctx).receiptKey() }.getOrNull()?.also { prefs.receiptKey = it })
            ?.let { Base64.decode(it, Base64.NO_WRAP) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        secureFiles(ctx.applicationContext, uris) { note = it; refresh++ }
    }
    // Uploads run in the background; refresh so progress shows up.
    // shortcut: re-reads every item's metadata on the main thread each tick; move to a background index if cases grow past a few hundred items.
    LaunchedEffect(Unit) { while (true) { delay(3_000); refresh++ } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.my_vault), stringResource(R.string.vault_sub), onBack)
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(Icons.Rounded.Lock, Sh.Mint)
                Text(
                    stringResource(R.string.vault_intro),
                    style = MaterialTheme.typography.bodySmall, color = Sh.Muted, modifier = Modifier.weight(1f),
                )
            }
            PrimaryButton(stringResource(R.string.vault_add)) { picker.launch(arrayOf("*/*")) }
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Sh.Mint) }
        }
        if (cases.any { it.counts().let { (saved, up) -> up < saved } }) {
            GhostButton(stringResource(if (uploading) R.string.vault_uploading else R.string.vault_upload_now), enabled = !uploading) {
                uploading = true
                scope.launch {
                    EvidenceStore.flushPending(ctx.applicationContext)
                    uploading = false
                    refresh++
                }
            }
        }
        if (cases.isEmpty()) Caption(stringResource(R.string.vault_empty))
        cases.forEach { CaseCard(it, receiptKey) }
    }
}

@Composable
private fun CaseCard(store: EvidenceStore, receiptKey: ByteArray?) {
    var open by remember { mutableStateOf(false) }
    val (saved, uploaded) = store.counts()
    var check by remember(store.caseId) { mutableStateOf<Int?>(-1) } // -1 = checking
    LaunchedEffect(store.caseId, saved) { check = runCatching { store.verify() }.getOrDefault(-2) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    GlassCard(Modifier.fillMaxWidth(), onClick = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(caseIcon(store.label), Sh.Lavender)
            Column(Modifier.weight(1f)) {
                Text(caseLabel(store.label), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(stringResource(R.string.vault_case_line, fmt.format(Date(store.createdMs())), saved), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (uploaded == saved) StatusPill(stringResource(R.string.vault_in_cloud), Sh.Mint)
            else StatusPill(stringResource(R.string.vault_n_of_m, uploaded, saved), Sh.Gold)
            when (val c = check) {
                -1 -> StatusPill(stringResource(R.string.vault_checking), Sh.Muted)
                -2 -> StatusPill(stringResource(R.string.vault_cant_check), Sh.Gold)
                null -> StatusPill(stringResource(R.string.vault_intact), Sh.Mint)
                else -> StatusPill(stringResource(R.string.vault_changed, c + 1), Sh.Danger)
            }
        }
        if (uploaded > 0) {
            val (good, bad, unsigned) = receiptCheck(store, receiptKey)
            when {
                bad > 0 -> StatusPill(stringResource(R.string.vault_sig_bad, bad), Sh.Danger)
                good > 0 && unsigned == 0 -> StatusPill(stringResource(R.string.vault_sig_ok), Sh.Mint)
                good > 0 -> StatusPill(stringResource(R.string.vault_sig_mixed, good, unsigned), Sh.Gold)
                else -> Text(stringResource(R.string.vault_sig_none), style = MaterialTheme.typography.labelSmall, color = Sh.Muted)
            }
        }
        if (open) {
            store.items().forEach { o ->
                val receipt = o.optJSONObject("receipt")?.optString("server_received_at").orEmpty()
                Column(Modifier.padding(top = 6.dp)) {
                    Text(
                        stringResource(R.string.vault_item_line, o.getInt("seq") + 1, itemKind(o.getString("kind")), sizeText(store.sizeOf(o)), fmt.format(Date(o.getLong("ts")))),
                        style = MaterialTheme.typography.bodySmall, color = Sh.Bone,
                    )
                    Text(
                        "SHA-256 ${o.getString("sha256").take(16)}…  " +
                            if (o.optBoolean("uploaded")) stringResource(R.string.vault_receipt, receipt) else stringResource(R.string.vault_waiting),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = Inter), color = Sh.Muted,
                    )
                }
            }
        } else {
            Text(stringResource(R.string.vault_tap_hint), style = MaterialTheme.typography.labelSmall, color = Sh.Muted)
        }
    }
}

/** (verified, invalid, unsigned) over the uploaded items' cloud receipts. */
private fun receiptCheck(store: EvidenceStore, key: ByteArray?): Triple<Int, Int, Int> {
    var good = 0; var bad = 0; var unsigned = 0
    store.items().filter { it.optBoolean("uploaded") }.forEach { o ->
        val r = o.optJSONObject("receipt")
        val sig = r?.optString("sig").orEmpty()
        if (r == null || key == null || sig.isBlank() || sig == "null") { unsigned++; return@forEach }
        val msg = ReceiptSignature.message(store.caseId, o.getInt("seq"), o.getString("sha256"), r.optString("server_received_at"))
        if (ReceiptSignature.verify(key, msg, runCatching { Base64.decode(sig, Base64.NO_WRAP) }.getOrDefault(ByteArray(0)))) good++ else bad++
    }
    return Triple(good, bad, unsigned)
}

@Composable
private fun itemKind(kind: String): String = when (kind) {
    "photo" -> stringResource(R.string.item_photo)
    "audio" -> stringResource(R.string.item_audio)
    "file" -> stringResource(R.string.item_file)
    else -> kind
}

/** Case labels are stored in English on disk; show them in her language. */
@Composable
private fun caseLabel(label: String): String = when (label) {
    "Black Box recording" -> stringResource(R.string.case_black_box)
    "SOS recording" -> stringResource(R.string.case_sos)
    "Taxi photo" -> stringResource(R.string.case_taxi)
    "Added from phone" -> stringResource(R.string.case_added)
    "Trip alarm" -> stringResource(R.string.case_trip)
    "Evidence" -> stringResource(R.string.case_evidence)
    else -> label
}

private fun caseIcon(label: String): ImageVector = when (label) {
    "Black Box recording", "SOS recording" -> Icons.Rounded.Mic
    "Taxi photo" -> Icons.Rounded.PhotoCamera
    "Added from phone" -> Icons.Rounded.FolderOpen
    "Trip alarm" -> Icons.Rounded.DirectionsCar
    else -> Icons.Rounded.Lock
}

private fun sizeText(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

// shortcut: whole files are read into memory, so anything over 25 MB is refused; use resumable uploads for long videos.
private const val MAX_EVIDENCE_BYTES = 25L * 1024 * 1024

/** Copies the picked files into one new vault case and uploads them; runs on past the screen. */
@OptIn(DelicateCoroutinesApi::class)
private fun secureFiles(ctx: Context, uris: List<Uri>, onStatus: (String) -> Unit) {
    if (uris.isEmpty()) return
    onStatus(ctx.getString(R.string.vault_securing, uris.size))
    GlobalScope.launch(Dispatchers.IO) {
        val here = LocationHub.lastKnown(ctx)
        val store = EvidenceStore(ctx, UUID.randomUUID().toString(), vault = true, label = "Added from phone")
        var tooBig = 0
        for (uri in uris) {
            val (name, size) = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1)) else null }
                ?: (null to -1L)
            if (size > MAX_EVIDENCE_BYTES) { tooBig++; continue }
            val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: continue
            val mime = ctx.contentResolver.getType(uri)
            val ext = name?.substringAfterLast('.', "")?.ifEmpty { null }
                ?: mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            store.add("file", bytes, System.currentTimeMillis(), here?.lat ?: 0.0, here?.lon ?: 0.0, mime, ext)
        }
        val (saved, _) = store.counts()
        val sent = store.flush(SupabaseApi.get(ctx))
        val skipped = if (tooBig > 0) ctx.getString(R.string.vault_skipped, tooBig) else ""
        onStatus(
            when {
                saved == 0 -> ctx.getString(R.string.vault_nothing_added) + skipped
                sent == saved -> ctx.getString(R.string.vault_sealed_cloud, saved) + skipped
                else -> ctx.getString(R.string.vault_sealed_local, saved) + skipped
            },
        )
    }
}
