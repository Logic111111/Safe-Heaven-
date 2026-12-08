package lk.safeheaven.ui.screens

import android.app.Activity
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import lk.safeheaven.sos.CheckIn
import lk.safeheaven.sos.Emergency
import lk.safeheaven.sos.Siren
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.band.BandService
import lk.safeheaven.blackbox.BlackBoxService
import lk.safeheaven.blackbox.EvidenceStore
import lk.safeheaven.core.PanicState
import lk.safeheaven.data.AlertLog
import lk.safeheaven.data.Prefs
import lk.safeheaven.sos.SosService
import lk.safeheaven.trip.Notifications
import lk.safeheaven.trip.ReplayController
import lk.safeheaven.trip.TripBus
import lk.safeheaven.ui.Perms
import lk.safeheaven.ui.components.Avatar
import lk.safeheaven.ui.components.Caption
import lk.safeheaven.ui.components.FeatureTile
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.SosHoldButton
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** Independent features; any of them can run alone or alongside the others. */
@Composable
fun HomeScreen(
    onStartTrip: () -> Unit,
    onOpenTrip: () -> Unit,
    onOpenSos: () -> Unit,
    onTaxiPhoto: () -> Unit,
    onVault: () -> Unit,
    onAlerts: () -> Unit,
    onSettings: () -> Unit,
    onCheckIn: () -> Unit,
    onFakeCall: () -> Unit,
    onCloud: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val trip by TripBus.state.collectAsState()
    val sos by SosService.status.collectAsState()
    val guarding by SosService.guarding.collectAsState()
    val blackBox by BlackBoxService.status.collectAsState()
    val alerts by AlertLog.entries.collectAsState()
    // Re-read permissions when she comes back from system settings.
    var resumed by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    // Anything recorded or captured while offline uploads once the app is opened again.
    LaunchedEffect(Unit) { EvidenceStore.flushPending(ctx.applicationContext) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(greeting(ctx), style = MaterialTheme.typography.bodyLarge, color = Sh.Muted)
                Text(
                    prefs.name.trim().substringBefore(' ').ifBlank { stringResource(R.string.home_welcome) },
                    style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Outfit), color = Sh.Bone,
                )
            }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.cd_settings), tint = Sh.Bone) }
        }
        ProtectionChip(guarding)

        val s = sos
        if (s == null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SosHoldButton(label = stringResource(R.string.home_hold), sublabel = stringResource(R.string.home_hold_sub)) {
                    if (Perms.granted(ctx, Perms.location)) {
                        SosService.trigger(ctx, "app")
                        startSosRecording(ctx)
                    } else Toast.makeText(ctx, ctx.getString(R.string.perm_off, ctx.getString(R.string.perm_location)), Toast.LENGTH_LONG).show()
                }
            }
            Caption(stringResource(R.string.home_hold_caption))
        } else {
            SosActiveBanner(s, onOpenSos)
        }

        Text(stringResource(R.string.home_tools), style = MaterialTheme.typography.titleLarge, color = Sh.Bone)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val tripActive = trip != PanicState.IDLE
            FeatureTile(
                Icons.Rounded.DirectionsCar, stringResource(R.string.trip_guard),
                stringResource(if (tripActive) R.string.home_trip_active else R.string.home_trip_idle),
                Sh.Rose, Modifier.weight(1f),
            ) {
                when {
                    tripActive -> onOpenTrip()
                    Perms.tripReady(ctx) -> onStartTrip()
                    else -> Toast.makeText(ctx, ctx.getString(R.string.perms_some_off), Toast.LENGTH_LONG).show()
                }
            }
            // A recording kept running by the Duress PIN must look idle (and can't be stopped from here).
            val recording = blackBox.takeUnless { prefs.sosHidden && BlackBoxService.forSos }
            FeatureTile(
                Icons.Rounded.Mic, stringResource(R.string.black_box),
                recording ?: stringResource(R.string.home_bb_idle),
                if (recording != null) Sh.Danger else Sh.Lavender, Modifier.weight(1f),
            ) {
                when {
                    recording != null -> BlackBoxService.stop(ctx)
                    blackBox != null -> Unit
                    Perms.granted(ctx, Perms.microphone) -> BlackBoxService.start(ctx)
                    else -> Toast.makeText(ctx, ctx.getString(R.string.perm_off, ctx.getString(R.string.perm_microphone)), Toast.LENGTH_LONG).show()
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureTile(Icons.Rounded.PhotoCamera, stringResource(R.string.taxi_photo), stringResource(R.string.home_taxi_sub), Sh.Gold, Modifier.weight(1f)) {
                if (Perms.granted(ctx, Perms.camera)) onTaxiPhoto()
                else Toast.makeText(ctx, ctx.getString(R.string.perm_off, ctx.getString(R.string.perm_camera)), Toast.LENGTH_LONG).show()
            }
            FeatureTile(Icons.Rounded.Lock, stringResource(R.string.my_vault), stringResource(R.string.home_vault_sub), Sh.Mint, Modifier.weight(1f), onClick = onVault)
        }

        val checkIn by CheckIn.deadline.collectAsState()
        val siren by Siren.on.collectAsState()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickAction(Icons.Rounded.PhoneInTalk, stringResource(R.string.fake_call), stringResource(R.string.home_fake_sub), Sh.Lavender, Modifier.weight(1f), onFakeCall)
            QuickAction(
                Icons.Rounded.Timer, stringResource(R.string.check_in),
                if (checkIn > 0) stringResource(R.string.home_check_until, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(checkIn)))
                else stringResource(R.string.home_check_idle),
                if (checkIn > 0) Sh.Mint else Sh.Gold, Modifier.weight(1f), onCheckIn,
            )
            QuickAction(
                Icons.Rounded.Campaign, stringResource(if (siren) R.string.siren_stop else R.string.siren),
                stringResource(if (siren) R.string.siren_on else R.string.siren_sub), Sh.Rose, Modifier.weight(1f)) {
                Siren.toggle(ctx)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CallChip(stringResource(R.string.call_police, Emergency.POLICE), Modifier.weight(1f)) { Emergency.call(ctx, Emergency.POLICE) }
            CallChip(stringResource(R.string.call_women, Emergency.WOMEN_HELPLINE), Modifier.weight(1f)) { Emergency.call(ctx, Emergency.WOMEN_HELPLINE) }
        }

        LinkRow(
            Icons.Rounded.History, Sh.Lavender, stringResource(R.string.alerts_sent),
            alerts.firstOrNull()?.let {
                stringResource(R.string.home_alerts_last, kindLabel(it.kind), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.timeMs)))
            } ?: stringResource(R.string.home_alerts_sub),
            onAlerts,
        )
        LinkRow(Icons.Rounded.CloudDownload, Sh.Mint, stringResource(R.string.cloud_title), stringResource(R.string.home_cloud_sub), onCloud)

        WristbandCard(ctx, prefs)
        CircleCard(prefs)

        key(resumed) { Warnings(ctx) }
        if (ReplayController.enabled) Caption(stringResource(R.string.home_test_route, ReplayController.scenario.label, ReplayController.speed.toInt()), Sh.Gold)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun QuickAction(icon: ImageVector, title: String, subtitle: String, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier, onClick = onClick) {
        IconBadge(icon, accent, 38)
        Text(title, style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Sh.Muted, maxLines = 1)
    }
}

@Composable
private fun CallChip(text: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Sh.Outline), colors = ButtonDefaults.outlinedButtonColors(contentColor = Sh.Bone),
    ) {
        Icon(Icons.Rounded.Call, null, tint = Sh.Rose, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Android 13+ auto-denies SMS for apps installed from an APK file ("restricted settings"). No app can
 * override that, so walk her through unlocking it in App info.
 */
@Composable
internal fun SmsHelp(ctx: Context) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Warning, Sh.Gold, 38)
            Text(stringResource(R.string.sms_help_title), style = MaterialTheme.typography.titleMedium, color = Sh.Gold)
        }
        Text(stringResource(R.string.sms_help_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.sms_help_open)) {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Xiaomi, Redmi and POCO phones (MIUI, HyperOS) block texts sent from the background unless allowed in their own screen. */
internal val isXiaomi: Boolean get() = android.os.Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

@Composable
internal fun XiaomiSmsCard(ctx: Context) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Warning, Sh.Gold, 38)
            Text(stringResource(R.string.xiaomi_sms_title), style = MaterialTheme.typography.titleMedium, color = Sh.Gold)
        }
        Text(stringResource(R.string.xiaomi_sms_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.xiaomi_sms_open)) {
            // The system's own "Other permissions" screen; falls back to App info where it does not exist.
            val miui = Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(miui) }.onFailure {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

/** Lets her circle save the number and know what a real alert will look like. */
internal fun sendTestText(ctx: Context) {
    val name = Prefs.get(ctx).name.ifBlank { "your contact" }
    lk.safeheaven.trip.SmsFallback.text(
        ctx, "Test text",
        "Hi, it's $name. I've added you to my Safe Heaven circle. If I'm ever in danger, my SOS will come from this number with my location.",
        null, null,
    )
    Toast.makeText(ctx, ctx.getString(R.string.test_text_toast), Toast.LENGTH_LONG).show()
}

/** Evidence from the first second of an SOS. Only possible while the app is on screen (Android microphone rule). */
internal fun startSosRecording(ctx: Context) {
    if (Perms.granted(ctx, Perms.microphone) && BlackBoxService.status.value == null) {
        runCatching { BlackBoxService.start(ctx, forSos = true) }
    }
}

private fun greeting(ctx: Context): String = ctx.getString(
    when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> R.string.greet_morning
        in 12..16 -> R.string.greet_afternoon
        else -> R.string.greet_evening
    },
)

@Composable
private fun ProtectionChip(guarding: Boolean) {
    val color = if (guarding) Sh.Mint else Sh.Gold
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(
            stringResource(if (guarding) R.string.home_protected else R.string.home_protecting),
            style = MaterialTheme.typography.bodySmall, color = color,
        )
    }
}

@Composable
private fun SosActiveBanner(status: String, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Sh.sosBackground)
            .border(1.dp, Sh.Rose.copy(alpha = 0.6f), RoundedCornerShape(24.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusPill(stringResource(R.string.sos_active_pill), Sh.Rose)
        Text(stringResource(R.string.home_help_on_way), style = MaterialTheme.typography.headlineMedium, color = Sh.Bone)
        Text(status, style = MaterialTheme.typography.bodyMedium, color = Sh.Muted)
        PrimaryButton(stringResource(R.string.home_open_sos), onClick = onOpen)
    }
}

@Composable
private fun LinkRow(icon: ImageVector, accent: Color, title: String, subtitle: String, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(icon, accent)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Sh.Muted)
        }
    }
}

@Composable
private fun CircleCard(prefs: Prefs) {
    val contacts = prefs.contacts
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.your_circle), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Text(stringResource(R.string.home_circle_sub), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        val ctx = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val palette = listOf(Sh.Rose, Sh.Lavender, Sh.Mint)
            contacts.forEachIndexed { i, c ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Avatar(c.name, palette[i % palette.size])
                    Text(c.name.substringBefore(' '), style = MaterialTheme.typography.labelMedium, color = Sh.Muted)
                }
            }
        }
        androidx.compose.material3.TextButton(onClick = { sendTestText(ctx) }) { Text(stringResource(R.string.home_test_text), color = Sh.Rose) }
    }
}

@Composable
private fun Warnings(ctx: Context) {
    val missing = buildList {
        if (!Perms.granted(ctx, Perms.location)) add(ctx.getString(R.string.perm_location))
        if (!Perms.granted(ctx, Perms.sms)) add(ctx.getString(R.string.perm_sms))
        if (!Perms.granted(ctx, Perms.microphone)) add(ctx.getString(R.string.perm_microphone))
        if (!Perms.granted(ctx, Perms.camera)) add(ctx.getString(R.string.perm_camera))
        if (!Perms.granted(ctx, Perms.notifications)) add(ctx.getString(R.string.perm_notifications))
        if (!Perms.granted(ctx, Perms.bluetooth)) add(ctx.getString(R.string.perm_nearby))
    }
    if (missing.isNotEmpty()) {
        WarningCard(
            stringResource(R.string.warn_off_title),
            stringResource(R.string.warn_off_body, missing.joinToString()),
            stringResource(R.string.open_app_settings),
        ) {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    if (!Perms.granted(ctx, Perms.sms)) SmsHelp(ctx)
    if (!Notifications.canUseFullScreenIntent(ctx)) {
        WarningCard(stringResource(R.string.warn_fsi_title), stringResource(R.string.warn_fsi_body), stringResource(R.string.open_setting)) {
            ctx.startActivity(Notifications.fullScreenIntentSettings(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

@Composable
private fun WarningCard(title: String, body: String, action: String, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Warning, Sh.Gold, 38)
            Text(title, style = MaterialTheme.typography.titleMedium, color = Sh.Gold)
        }
        Text(body, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(action, onClick = onClick)
    }
}

@Composable
private fun WristbandCard(ctx: Context, prefs: Prefs) {
    val status by BandService.status.collectAsState()
    var paired by remember { mutableStateOf(prefs.bandAddress != null) }
    var note by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val address = if (res.resultCode == Activity.RESULT_OK) BandService.addressFrom(res.data) else null
        if (address == null) {
            note = ctx.getString(R.string.band_pair_cancelled)
        } else {
            prefs.bandAddress = address
            paired = true
            note = null
            BandService.start(ctx)
        }
    }
    // Opening the app with a paired band (re)starts the link, e.g. after Bluetooth was switched back on.
    LaunchedEffect(paired) { if (paired) runCatching { BandService.start(ctx) } }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconBadge(Icons.Rounded.Watch, Sh.Lavender)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.band_title), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
                Text(
                    if (paired) status ?: stringResource(R.string.band_connecting) else stringResource(R.string.band_idle),
                    style = MaterialTheme.typography.bodySmall, color = if (paired) Sh.Mint else Sh.Muted,
                )
            }
        }
        if (!paired) {
            GhostButton(stringResource(R.string.band_pair), enabled = Perms.granted(ctx, Perms.bluetooth)) {
                note = ctx.getString(R.string.band_looking)
                val cdm = ctx.getSystemService(CompanionDeviceManager::class.java)
                if (cdm == null) {
                    note = ctx.getString(R.string.band_no_cdm)
                } else {
                    cdm.associate(
                        BandService.pairingRequest(),
                        object : CompanionDeviceManager.Callback() {
                            override fun onAssociationPending(sender: IntentSender) {
                                launcher.launch(IntentSenderRequest.Builder(sender).build())
                            }

                            @Deprecated("Android 12 and older")
                            override fun onDeviceFound(sender: IntentSender) {
                                launcher.launch(IntentSenderRequest.Builder(sender).build())
                            }

                            override fun onFailure(error: CharSequence?) {
                                note = ctx.getString(R.string.band_not_found, error ?: ctx.getString(R.string.no_details))
                            }
                        },
                        null,
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(stringResource(R.string.band_test), Modifier.weight(1f)) { BandService.send(BandService.ALERT) }
                GhostButton(stringResource(R.string.band_forget), Modifier.weight(1f)) {
                    BandService.forget(ctx)
                    paired = false
                }
            }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Sh.Muted) }
    }
}
