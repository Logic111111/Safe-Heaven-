package lk.safeheaven.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.core.PinVault
import lk.safeheaven.data.Prefs
import lk.safeheaven.safety.Biometric
import lk.safeheaven.safety.PinVerifier
import lk.safeheaven.ui.theme.Sh

/**
 * Proves the owner is the one acting: fingerprint first, PIN pad always available.
 * Reports REAL (fingerprint or Real PIN) or DURESS (Duress PIN); wrong PINs just reset the pad.
 */
@Composable
fun VerifySheet(title: String, onResult: (PinVault.Match) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pinLength = remember { Prefs.get(ctx).pinLength }
    val hasFinger = remember { Biometric.available(ctx) }
    var wrong by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    val fingerprint = {
        Biometric.prompt(ctx, title, ctx.getString(R.string.verify_touch), onSuccess = { onResult(PinVault.Match.REAL) }, onFallback = {})
    }
    LaunchedEffect(Unit) { if (hasFinger) fingerprint() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Sh.background).padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = Sh.Bone, textAlign = TextAlign.Center)
                Text(
                    stringResource(if (hasFinger) R.string.verify_finger_or_pin else R.string.verify_pin),
                    style = MaterialTheme.typography.bodyMedium, color = Sh.Muted,
                )
                if (hasFinger) {
                    TextButton(onClick = fingerprint) {
                        Icon(Icons.Rounded.Fingerprint, null, tint = Sh.Rose, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.verify_use_finger), color = Sh.Rose, style = MaterialTheme.typography.labelLarge)
                    }
                }
                PinPad(pinLength, enabled = !checking, resetKey = wrong) { pin ->
                    checking = true
                    scope.launch {
                        val m = PinVerifier.verify(ctx, pin)
                        checking = false
                        if (m == PinVault.Match.NONE) wrong++ else onResult(m)
                    }
                }
                if (wrong > 0) Text(stringResource(R.string.verify_wrong), color = Sh.Danger, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = Sh.Muted) }
            }
        }
    }
}
