package lk.safeheaven.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import lk.safeheaven.BuildConfig
import lk.safeheaven.R
import lk.safeheaven.ui.Lang
import lk.safeheaven.band.BandService
import lk.safeheaven.blackbox.EvidenceStore
import lk.safeheaven.data.Prefs
import lk.safeheaven.mesh.BluetoothSelfTest
import lk.safeheaven.trip.ReplayController
import lk.safeheaven.trip.TripBus
import lk.safeheaven.trip.TripService
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.GlassCard
import lk.safeheaven.ui.components.ScreenHeader
import lk.safeheaven.ui.components.ToggleRow
import lk.safeheaven.ui.theme.Inter
import lk.safeheaven.ui.theme.Sh

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onRedoSetup: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    var disguise by remember { mutableStateOf(prefs.disguiseAlarmCancelled) }
    // Testing tools stay hidden until the version line is tapped 7 times (like Android's developer options).
    var tools by remember { mutableStateOf(prefs.demoMode) }
    var taps by remember { mutableIntStateOf(0) }
    var volunteer by remember { mutableStateOf(prefs.volunteer) }
    val community by lk.safeheaven.sos.Volunteer.community.collectAsState()
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader(stringResource(R.string.settings), onBack = onBack)

        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_duress_title), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
            Text(
                stringResource(R.string.set_duress_body),
                style = MaterialTheme.typography.bodySmall, color = Sh.Muted,
            )
            ToggleRow(
                stringResource(R.string.set_disguise_title), stringResource(R.string.set_disguise_body),
                disguise,
            ) { disguise = it; prefs.disguiseAlarmCancelled = it }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_details), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
            Text(stringResource(R.string.set_details_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            GhostButton(stringResource(R.string.set_edit), onClick = onRedoSetup)
            GhostButton(stringResource(R.string.set_test_text)) { sendTestText(ctx) }
        }
        if (isXiaomi) XiaomiSmsCard(ctx)

        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.set_language), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
            Text(stringResource(R.string.set_language_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            val current = remember { Lang.current(ctx) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Lang.options.forEach { (tag, label) ->
                    FilterChip(
                        selected = current == tag,
                        onClick = { (ctx as? android.app.Activity)?.let { Lang.set(it, tag) } },
                        label = { Text(if (tag.isEmpty()) stringResource(R.string.lang_system) else label) },
                    )
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            ToggleRow(stringResource(R.string.vol_set_title), stringResource(R.string.vol_set_body), volunteer) {
                volunteer = it; prefs.volunteer = it
                if (!it) scope.launch { lk.safeheaven.sos.Volunteer.leave(ctx) }
            }
            if (volunteer && community > 0) {
                Text(stringResource(R.string.vol_community, community), style = MaterialTheme.typography.bodySmall, color = Sh.Mint)
            }
        }

        GatewayCard(prefs)

        if (tools) TestingTools(prefs) { tools = false; prefs.demoMode = false; taps = 0 }

        Text(
            stringResource(R.string.set_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall, color = Sh.Muted,
            modifier = Modifier.fillMaxWidth().clickable {
                taps++
                if (taps >= 7 && !tools) {
                    tools = true
                    prefs.demoMode = true
                    Toast.makeText(ctx, ctx.getString(R.string.tools_unlocked), Toast.LENGTH_SHORT).show()
                }
            }.padding(vertical = 12.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestingTools(prefs: Prefs, onHide: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var gateway by remember { mutableStateOf(prefs.gatewayOnlyRelayed) }
    var replay by remember { mutableStateOf(ReplayController.enabled) }
    var scenario by remember { mutableStateOf(ReplayController.scenario) }
    var speed by remember { mutableStateOf(ReplayController.speed) }
    var gpxNote by remember { mutableStateOf("") }
    var tamperNote by remember { mutableStateOf<String?>(null) }
    var tripNote by remember { mutableStateOf<String?>(null) }
    val log by TripBus.logLines.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            gpxNote = runCatching { ctx.getString(R.string.tools_points_loaded, ReplayController.loadCustom(ctx, uri)) }
                .getOrElse { ctx.getString(R.string.tools_gpx_error, it.message.orEmpty()) }
            scenario = ReplayController.scenario
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.tools_title), style = MaterialTheme.typography.titleMedium, color = Sh.Gold)
        Text(stringResource(R.string.tools_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        ToggleRow(stringResource(R.string.tools_gateway), stringResource(R.string.tools_gateway_body), gateway) {
            gateway = it; prefs.gatewayOnlyRelayed = it
        }
        ToggleRow(stringResource(R.string.tools_replay), stringResource(R.string.tools_replay_body), replay) {
            replay = it; ReplayController.enabled = it
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReplayController.Scenario.entries.forEach { sc ->
                FilterChip(selected = scenario == sc, onClick = {
                    if (sc == ReplayController.Scenario.CUSTOM) picker.launch(arrayOf("*/*"))
                    else { scenario = sc; ReplayController.scenario = sc }
                }, label = { Text(sc.label) })
            }
            listOf(1.0, 5.0, 10.0, 20.0).forEach { sp ->
                FilterChip(selected = speed == sp, onClick = { speed = sp; ReplayController.speed = sp }, label = { Text("${sp.toInt()}×") })
            }
        }
        if (gpxNote.isNotBlank()) Text(gpxNote, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.tools_arrive)) {
            tripNote = TripService.arrivalMessage(ctx, TripService.verifyArrival())
        }
        Text(stringResource(R.string.tools_arrive_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.tools_force_end)) {
            tripNote = ctx.getString(if (TripService.forceEnd(ctx)) R.string.tools_trip_ended else R.string.tools_no_trip)
        }
        Text(tripNote ?: stringResource(R.string.tools_force_end_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.tools_band)) { BandService.pressed(ctx) }
        GhostButton(stringResource(R.string.tools_tamper)) {
            tamperNote = when (EvidenceStore.cases(ctx).firstOrNull()?.tamperToggle()) {
                true -> ctx.getString(R.string.tools_tampered)
                false -> ctx.getString(R.string.tools_restored)
                null -> ctx.getString(R.string.tools_vault_empty)
            }
        }
        tamperNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Sh.Muted) }
        GhostButton(stringResource(R.string.tools_bt_test)) {
            scope.launch { TripBus.log("BT test: " + BluetoothSelfTest.run(ctx).message) }
        }
        Text(stringResource(R.string.tools_telemetry), style = MaterialTheme.typography.labelLarge, color = Sh.Bone)
        log.take(30).forEach { Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = Inter), color = Sh.Muted) }
        if (log.isEmpty()) Text(stringResource(R.string.tools_no_events), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.tools_hide), onClick = onHide)
    }
}

/** Offline SOS by SMS: where this phone texts its SOS without internet, and whether this phone is a gateway itself. */
@Composable
private fun GatewayCard(prefs: Prefs) {
    val ctx = LocalContext.current
    var number by remember { mutableStateOf(prefs.gatewayNumber) }
    var gateway by remember { mutableStateOf(prefs.smsGateway) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        gateway = ok
        prefs.smsGateway = ok
        if (!ok) Toast.makeText(ctx, ctx.getString(R.string.gw_permission), Toast.LENGTH_LONG).show()
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.gw_title), style = MaterialTheme.typography.titleMedium, color = Sh.Bone)
        Text(stringResource(R.string.gw_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        androidx.compose.material3.OutlinedTextField(
            number,
            { v -> number = v.filter { it.isDigit() || it == '+' }; prefs.gatewayNumber = number },
            label = { Text(stringResource(R.string.gw_number)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
        )
        // Only the gateway edition can receive texts (see app/src/gateway/AndroidManifest.xml).
        if (BuildConfig.BUILD_TYPE == "gateway") ToggleRow(stringResource(R.string.gw_mode_title), stringResource(R.string.gw_mode_body), gateway) { on ->
            when {
                !on -> { gateway = false; prefs.smsGateway = false }
                ctx.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED -> {
                    gateway = true; prefs.smsGateway = true
                }
                else -> ask.launch(android.Manifest.permission.RECEIVE_SMS)
            }
        }
    }
}
