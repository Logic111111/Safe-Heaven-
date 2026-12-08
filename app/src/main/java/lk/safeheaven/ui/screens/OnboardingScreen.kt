package lk.safeheaven.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.core.PinVault
import lk.safeheaven.data.Contact
import lk.safeheaven.data.KeyVault
import lk.safeheaven.data.Prefs
import lk.safeheaven.mesh.BluetoothSelfTest
import lk.safeheaven.mesh.MeshScanner
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.Notifications
import lk.safeheaven.ui.Perms
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.ShCard
import lk.safeheaven.ui.components.StatusPill
import lk.safeheaven.ui.components.ToggleRow
import lk.safeheaven.ui.components.IconBadge
import lk.safeheaven.ui.theme.Outfit
import lk.safeheaven.ui.theme.Sh
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector

private const val STEPS = 7

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    var step by remember { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Rounded.Shield, Sh.Rose, 48)
            Text("Safe Heaven", style = MaterialTheme.typography.headlineLarge.copy(fontFamily = Outfit), color = Sh.Bone)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(STEPS) { i ->
                Box(
                    Modifier.height(6.dp).width(if (i == step) 28.dp else 12.dp).clip(RoundedCornerShape(50))
                        .background(if (i <= step) Sh.Rose else Sh.Outline),
                )
            }
        }
        when (step) {
            0 -> WelcomeStep { step++ }
            1 -> ProfileStep(prefs) { step++ }
            2 -> ContactsStep(prefs) { step++ }
            3 -> PinStep(prefs) { step++ }
            4 -> PermissionsStep { step++ }
            5 -> VolunteerStep(prefs) { step++ }
            6 -> BluetoothStep(prefs) {
                prefs.onboarded = true
                MeshScanner(ctx).start()
                onDone()
            }
        }
    }
}

@Composable
private fun WelcomeStep(next: () -> Unit) {
    Text(stringResource(R.string.onb_hero), style = MaterialTheme.typography.headlineLarge, color = Sh.Bone)
    Text(
        stringResource(R.string.onb_intro),
        style = MaterialTheme.typography.bodyLarge, color = Sh.Muted,
    )
    ShCard {
        Promise(Icons.Rounded.NotificationsActive, stringResource(R.string.onb_p1))
        Promise(Icons.Rounded.Fingerprint, stringResource(R.string.onb_p2))
        Promise(Icons.Rounded.DirectionsCar, stringResource(R.string.onb_p3))
        Promise(Icons.Rounded.Lock, stringResource(R.string.onb_p4))
    }
    Text(stringResource(R.string.onb_time), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
    PrimaryButton(stringResource(R.string.onb_start), onClick = next)
}

@Composable
private fun Promise(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, Sh.Rose, 36)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Sh.Bone, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun field(label: String, value: String, onChange: (String) -> Unit, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Sh.Rose, unfocusedBorderColor = Sh.Outline, focusedLabelColor = Sh.Rose,
        ),
    )
}

@Composable
private fun ProfileStep(prefs: Prefs, next: () -> Unit) {
    var name by remember { mutableStateOf(prefs.name) }
    var phone by remember { mutableStateOf(prefs.phone) }
    Text(stringResource(R.string.onb_about), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.onb_about_body), color = Sh.Muted, style = MaterialTheme.typography.bodyMedium)
    field(stringResource(R.string.onb_your_name), name, { name = it })
    field(stringResource(R.string.onb_your_phone), phone, { phone = it }, KeyboardType.Phone)
    PrimaryButton(stringResource(R.string.continue_btn), enabled = name.isNotBlank()) {
        prefs.name = name.trim(); prefs.phone = phone.trim(); next()
    }
}

@Composable
private fun ContactsStep(prefs: Prefs, next: () -> Unit) {
    val existing = prefs.contacts
    val names = remember { mutableStateOf(List(3) { existing.getOrNull(it)?.name ?: "" }) }
    val phones = remember { mutableStateOf(List(3) { existing.getOrNull(it)?.phone ?: "" }) }
    val ctx = LocalContext.current
    var pickFor by remember { mutableIntStateOf(-1) }
    // Picking one phone number grants read access to just that entry: no contacts permission needed.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        val i = pickFor
        if (res.resultCode == android.app.Activity.RESULT_OK && uri != null && i in 0..2) {
            runCatching {
                ctx.contentResolver.query(
                    uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        names.value = names.value.toMutableList().also { it[i] = c.getString(0).orEmpty() }
                        phones.value = phones.value.toMutableList().also { it[i] = c.getString(1).orEmpty().filter { ch -> ch.isDigit() || ch == '+' } }
                    }
                }
            }
        }
    }
    Text(stringResource(R.string.your_circle), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.onb_circle_body),
        color = Sh.Muted, style = MaterialTheme.typography.bodyMedium)
    repeat(3) { i ->
        ShCard {
            Text(stringResource(R.string.onb_contact_n, i + 1), style = MaterialTheme.typography.titleMedium)
            field(stringResource(R.string.onb_name), names.value[i], { v -> names.value = names.value.toMutableList().also { it[i] = v } })
            field(stringResource(R.string.onb_phone), phones.value[i], { v -> phones.value = phones.value.toMutableList().also { it[i] = v } }, KeyboardType.Phone)
            androidx.compose.material3.TextButton(onClick = {
                pickFor = i
                runCatching { picker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
            }) { Text(stringResource(R.string.onb_pick), color = Sh.Rose) }
        }
    }
    val valid = (0..2).any { names.value[it].isNotBlank() && phones.value[it].isNotBlank() }
    PrimaryButton(stringResource(R.string.continue_btn), enabled = valid) {
        prefs.contacts = (0..2).filter { names.value[it].isNotBlank() && phones.value[it].isNotBlank() }
            .map { Contact(names.value[it].trim(), phones.value[it].trim()) }
        next()
    }
}

@Composable
private fun PinStep(prefs: Prefs, next: () -> Unit) {
    var real by remember { mutableStateOf("") }
    var duress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Text(stringResource(R.string.onb_pins), style = MaterialTheme.typography.headlineMedium)
    Text(
        stringResource(R.string.onb_pins_body),
        color = Sh.Muted, style = MaterialTheme.typography.bodyMedium,
    )
    field(stringResource(R.string.onb_real_pin), real, { real = it.filter(Char::isDigit).take(6) }, KeyboardType.NumberPassword, secret = true)
    field(stringResource(R.string.onb_duress_pin), duress, { duress = it.filter(Char::isDigit).take(6) }, KeyboardType.NumberPassword, secret = true)
    error?.let { Text(it, color = Sh.Danger, style = MaterialTheme.typography.bodyMedium) }
    PrimaryButton(stringResource(R.string.onb_save_pins), enabled = !busy && real.length >= 4 && duress.length >= 4) {
        when (val c = PinVault.validatePair(real, duress, prefs.demoMode)) {
            is PinVault.Check.Rejected -> error = c.reason
            PinVault.Check.Ok -> {
                busy = true
                scope.launch {
                    val (r, d) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        PinVault.hash(real) to PinVault.hash(duress)
                    }
                    prefs.setPins(r, d, real.length)
                    next()
                }
            }
        }
    }
}

@Composable
private fun PermissionsStep(next: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    @Composable
    fun row(title: String, why: String, ok: Boolean, action: () -> Unit) {
        ShCard {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(why, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            if (ok) StatusPill(stringResource(R.string.granted), Sh.Mint) else PrimaryButton(stringResource(R.string.grant), onClick = action)
        }
    }
    val recomposeOnResume = tick // forces recomposition after returning from system settings

    Text(stringResource(R.string.onb_perms), style = MaterialTheme.typography.headlineMedium)
    row(stringResource(R.string.perm_location), stringResource(R.string.onb_perm_location), Perms.granted(ctx, Perms.location)) { launcher.launch(Perms.location) }
    row(stringResource(R.string.onb_perm_bg), stringResource(R.string.onb_perm_bg_body),
        Perms.backgroundLocation(ctx)) {
        if (Perms.granted(ctx, Perms.location)) bgLauncher.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else launcher.launch(Perms.location)
    }
    row(stringResource(R.string.perm_microphone), stringResource(R.string.onb_perm_mic), Perms.granted(ctx, Perms.microphone)) { launcher.launch(Perms.microphone) }
    row(stringResource(R.string.perm_camera), stringResource(R.string.onb_perm_camera), Perms.granted(ctx, Perms.camera)) { launcher.launch(Perms.camera) }
    if (Perms.notifications.isNotEmpty()) {
        row(stringResource(R.string.perm_notifications), stringResource(R.string.onb_perm_notif), Perms.granted(ctx, Perms.notifications)) { launcher.launch(Perms.notifications) }
    }
    if (Perms.bluetooth.isNotEmpty()) {
        row(stringResource(R.string.onb_perm_bt), stringResource(R.string.onb_perm_bt_body), Perms.granted(ctx, Perms.bluetooth)) { launcher.launch(Perms.bluetooth) }
    }
    row(stringResource(R.string.perm_sms), stringResource(R.string.onb_perm_sms), Perms.granted(ctx, Perms.sms)) { launcher.launch(Perms.sms) }
    if (!Perms.granted(ctx, Perms.sms)) SmsHelp(ctx)
    if (isXiaomi) XiaomiSmsCard(ctx)
    row(stringResource(R.string.onb_perm_phone), stringResource(R.string.onb_perm_phone_body), Perms.granted(ctx, Perms.phone)) { launcher.launch(Perms.phone) }

    val fsi = Notifications.canUseFullScreenIntent(ctx)
    ShCard {
        Text(stringResource(R.string.onb_lock), style = MaterialTheme.typography.titleMedium)
        Text(
            if (Build.VERSION.SDK_INT >= 34)
                stringResource(R.string.onb_lock_14)
            else stringResource(R.string.onb_lock_old),
            style = MaterialTheme.typography.bodySmall, color = Sh.Muted,
        )
        if (fsi) StatusPill(stringResource(R.string.allowed), Sh.Mint) else PrimaryButton(stringResource(R.string.open_setting)) {
            ctx.startActivity(Notifications.fullScreenIntentSettings(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    ShCard {
        Text(stringResource(R.string.onb_battery), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.onb_battery_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        GhostButton(stringResource(R.string.open_app_settings)) {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    val ready = Perms.tripReady(ctx)
    PrimaryButton(stringResource(if (ready) R.string.continue_btn else R.string.onb_grant_first), enabled = ready, onClick = next)
}

/** Joins the volunteer community: alerted when another member's SOS is within 1 km. Changeable in Settings. */
@Composable
private fun VolunteerStep(prefs: Prefs, next: () -> Unit) {
    Text(stringResource(R.string.vol_onb_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.vol_onb_body), color = Sh.Muted, style = MaterialTheme.typography.bodyMedium)
    ShCard {
        Promise(Icons.Rounded.VolunteerActivism, stringResource(R.string.vol_onb_p1))
        Promise(Icons.Rounded.Lock, stringResource(R.string.vol_onb_p2))
        Promise(Icons.Rounded.Favorite, stringResource(R.string.vol_onb_p3))
    }
    PrimaryButton(stringResource(R.string.vol_onb_yes)) { prefs.volunteer = true; next() }
    GhostButton(stringResource(R.string.vol_onb_no)) { prefs.volunteer = false; next() }
}

@Composable
private fun BluetoothStep(prefs: Prefs, finish: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<BluetoothSelfTest.Result?>(null) }
    var running by remember { mutableStateOf(false) }
    var registering by remember { mutableStateOf(false) }
    var regNote by remember { mutableStateOf<String?>(null) }
    val api = remember { SupabaseApi.get(ctx) }

    Text(stringResource(R.string.onb_bt_title), style = MaterialTheme.typography.headlineMedium)
    Text(
        stringResource(R.string.onb_bt_body),
        style = MaterialTheme.typography.bodyMedium, color = Sh.Muted,
    )
    GhostButton(stringResource(R.string.onb_bt_open)) {
        ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    PrimaryButton(stringResource(if (running) R.string.onb_bt_testing else R.string.onb_bt_run), enabled = !running) {
        running = true
        scope.launch {
            val r = BluetoothSelfTest.run(ctx)
            result = r
            if (r.ok) prefs.bluetoothTestPassed = true
            running = false
        }
    }
    result?.let { r ->
        ShCard {
            StatusPill(stringResource(if (r.ok) R.string.passed else R.string.failed), if (r.ok) Sh.Mint else Sh.Danger)
            Text(r.message, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.onb_airplane, stringResource(if (r.airplaneMode) R.string.on else R.string.off)), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        }
    }
    regNote?.let { Text(it, color = Sh.Gold, style = MaterialTheme.typography.bodySmall) }
    Spacer(Modifier.height(4.dp))
    PrimaryButton(
        stringResource(if (registering) R.string.onb_setting_up else if (prefs.bluetoothTestPassed) R.string.onb_finish else R.string.onb_finish_untested),
        enabled = !registering,
    ) {
        registering = true
        scope.launch {
            // Mesh keys are created on-device (Keystore-sealed) and shared once with the server.
            runCatching { KeyVault.meshKeyMaterial(prefs) }
            if (api.configured) {
                runCatching { api.register() }.onFailure {
                    regNote = ctx.getString(R.string.onb_server_fail, it.message.orEmpty())
                }
            } else {
                regNote = ctx.getString(R.string.onb_no_server)
            }
            registering = false
            finish()
        }
    }
}
