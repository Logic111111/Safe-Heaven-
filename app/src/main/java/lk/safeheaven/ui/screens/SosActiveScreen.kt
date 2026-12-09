package lk.safeheaven.ui.screens

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.PinVault
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.blackbox.BlackBoxService
import lk.safeheaven.data.AlertLog
import lk.safeheaven.sos.Emergency
import lk.safeheaven.sos.SosService
import lk.safeheaven.sos.Siren
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.PulseRings
import lk.safeheaven.ui.components.SafeMap
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.components.VerifySheet
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh

/** Live SOS: who is coming, who was texted, where the nearest help is. Stays until she proves she is safe. */
@Composable
fun SosActiveScreen(onHome: () -> Unit) {
    val ctx = LocalContext.current
    val status by SosService.status.collectAsState()
    val startedAt by SosService.startedAt.collectAsState()
    val logId by SosService.lastLogId.collectAsState()
    val entries by AlertLog.entries.collectAsState()
    val fix by SosService.location.collectAsState()
    val responders by SosService.responders.collectAsState()
    val havens by SosService.havens.collectAsState()
    val siren by Siren.on.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var verifying by remember { mutableStateOf(false) }
    var sentAgain by remember { mutableStateOf(false) }
    val btAdapter = remember { ctx.getSystemService(BluetoothManager::class.java)?.adapter }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val entry = entries.firstOrNull { it.id == logId }

    Box(Modifier.fillMaxSize().background(Sh.sosBackground)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onHome) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back_home), tint = Sh.Bone) }
                Box(Modifier.weight(1f))
                StatusPill(stringResource(R.string.sos_live), Sh.Rose)
            }
            Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
                PulseRings(Sh.Rose, Modifier.fillMaxSize())
                Box(
                    Modifier.size(92.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFFFF9BBB), Sh.Rose, Sh.RoseDeep)))
                        .border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Shield, null, tint = Sh.OnRose, modifier = Modifier.size(46.dp)) }
            }
            Text(
                stringResource(R.string.sos_title), style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Outfit),
                color = Sh.Bone, textAlign = TextAlign.Center,
            )
            if (startedAt > 0) {
                val s = ((now - startedAt) / 1000).coerceAtLeast(0)
                Text(stringResource(R.string.sos_started_ago, s / 60, s % 60), style = MaterialTheme.typography.bodyMedium, color = Sh.Muted)
            }
            Text(status ?: stringResource(R.string.sos_active_short), style = MaterialTheme.typography.bodyMedium, color = Sh.Bone, textAlign = TextAlign.Center)

            // Airplane Mode often turns Bluetooth off, and then no phone nearby can relay her SOS. Re-checked each second.
            if (btAdapter != null && !btAdapter.isEnabled) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sos_bt_off), style = MaterialTheme.typography.bodyMedium, color = Sh.Gold)
                    GhostButton(stringResource(R.string.sos_bt_turn_on)) {
                        // The system "turn on Bluetooth?" prompt; Bluetooth settings if this phone refuses it.
                        runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }

            if (responders.isNotEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sos_help_title), style = MaterialTheme.typography.titleMedium, color = Sh.Mint)
                    responders.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBadge(if (r.kind == "haven") Icons.Rounded.Storefront else Icons.Rounded.Favorite, Sh.Mint, 36)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(when (r.kind) { "haven" -> R.string.sos_haven_ready; "volunteer" -> R.string.sos_volunteer_coming; else -> R.string.sos_contact_coming }, r.name),
                                    style = MaterialTheme.typography.bodyLarge, color = Sh.Bone,
                                )
                                if (r.atMs > 0) Text(stringResource(R.string.min_ago, ((now - r.atMs) / 60_000).coerceAtLeast(0).toInt()), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CallButton(stringResource(R.string.call_police, Emergency.POLICE), Modifier.weight(1f)) { Emergency.call(ctx, Emergency.POLICE) }
                CallButton(stringResource(R.string.call_women, Emergency.WOMEN_HELPLINE), Modifier.weight(1f)) { Emergency.call(ctx, Emergency.WOMEN_HELPLINE) }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.your_circle), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                if (entry == null || entry.contacts.isEmpty()) {
                    Text(stringResource(R.string.sos_texting), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
                } else {
                    entry.contacts.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, style = MaterialTheme.typography.bodyLarge, color = Sh.Bone, modifier = Modifier.weight(1f))
                            StatusPill(smsLabel(c.status), smsColor(c.status))
                        }
                    }
                }
                entry?.havens?.let {
                    Text(
                        if (it > 0) stringResource(R.string.sos_havens_alerted, it) else stringResource(R.string.sos_in_cloud),
                        style = MaterialTheme.typography.bodySmall, color = Sh.Mint,
                    )
                }
            }

            Box(Modifier.fillMaxWidth().height(220.dp)) {
                SafeMap(
                    Modifier.fillMaxSize(), me = fix?.let { LatLng(it.lat, it.lon) }, follow = true,
                    extra = havens.map { LatLng(it.lat, it.lon) }, meAccuracyM = fix?.accuracyM,
                )
                if (fix == null) {
                    Text(
                        stringResource(R.string.finding_location), style = MaterialTheme.typography.bodySmall, color = Sh.Muted,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }

            if (havens.isNotEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sos_nearest), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                    havens.forEach { h ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(h.name, style = MaterialTheme.typography.bodyLarge, color = Sh.Bone)
                                Text(
                                    stringResource(R.string.sos_haven_line, havenType(h.type), h.distanceM, stringResource(if (h.open) R.string.open_now else R.string.closed)),
                                    style = MaterialTheme.typography.bodySmall, color = if (h.open) Sh.Mint else Sh.Muted,
                                )
                            }
                            TextButton(onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${h.lat},${h.lon}&travelmode=walking"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, null, tint = Sh.Rose, modifier = Modifier.padding(end = 4.dp))
                                Text(stringResource(R.string.walk_there), color = Sh.Rose)
                            }
                        }
                    }
                }
            }

            PrimaryButton(stringResource(if (sentAgain) R.string.sos_sent_again else R.string.sos_send_again)) {
                SosService.trigger(ctx, "manual")
                startSosRecording(ctx)
                sentAgain = true
            }
            Caption(stringResource(R.string.sos_send_again_caption))
            GhostButton(stringResource(if (siren) R.string.sos_siren_stop else R.string.sos_siren_start)) { Siren.toggle(ctx) }
            Caption(stringResource(R.string.sos_siren_caption))
            GhostButton(stringResource(R.string.im_safe_now)) { verifying = true }
            Caption(stringResource(R.string.sos_keeps_running))
        }
    }

    if (verifying) {
        VerifySheet(
            title = stringResource(R.string.are_you_safe),
            onResult = { m ->
                verifying = false
                Siren.stop()
                if (m == PinVault.Match.REAL && BlackBoxService.forSos) BlackBoxService.stop(ctx)
                // Duress PIN: looks exactly like stopping, but the alert keeps running silently.
                SosService.stop(ctx, hidden = m == PinVault.Match.DURESS)
                onHome()
            },
            onDismiss = { verifying = false },
        )
    }
}

@Composable
private fun CallButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick, modifier = modifier.height(52.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, Sh.Rose.copy(alpha = 0.6f)),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = Sh.Bone),
    ) {
        Icon(Icons.Rounded.Call, null, tint = Sh.Rose, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** SMS results are stored in English (AlertLog); show them in her language. */
@Composable
internal fun smsLabel(status: String): String = stringResource(
    when {
        status == AlertLog.DELIVERED -> R.string.sms_delivered
        status == AlertLog.SENT -> R.string.sms_sent
        status == AlertLog.SENDING -> R.string.sms_sending
        status.contains("permission") -> R.string.sms_failed_permission
        status.contains("signal") -> R.string.sms_failed_signal
        status.contains("radio") -> R.string.sms_failed_radio
        else -> R.string.sms_failed
    },
)

@Composable
internal fun havenType(type: String): String = when (type) {
    "pharmacy" -> stringResource(R.string.type_pharmacy)
    "police" -> stringResource(R.string.type_police)
    "hospital" -> stringResource(R.string.type_hospital)
    "shop" -> stringResource(R.string.type_shop)
    else -> type
}

internal fun smsColor(status: String): Color = when {
    status == AlertLog.SENT -> Sh.Mint
    status.startsWith("Failed") -> Sh.Danger
    else -> Sh.Gold
}
