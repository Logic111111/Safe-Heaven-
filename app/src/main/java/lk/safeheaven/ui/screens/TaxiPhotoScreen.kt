package lk.safeheaven.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.blackbox.EvidenceStore
import lk.safeheaven.core.PlateNormalizer
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.data.Prefs
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.trip.SmsFallback
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.theme.Sh
import java.util.UUID

/** Taxi Photo, independent of trips: the plate photo goes straight into the evidence vault. */
@OptIn(DelicateCoroutinesApi::class)
@Composable
fun TaxiPhotoScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var shot by remember { mutableStateOf<PlateShot?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var plate by remember { mutableStateOf("") }
    var vaultStatus by remember { mutableStateOf("") }
    var shareStatus by remember { mutableStateOf<String?>(null) }

    val s = shot
    if (s == null) {
        CameraStage(
            scanning = scanning,
            onCaptured = { bmp ->
                scanning = true
                scope.launch {
                    val r = readPlate(ctx, bmp)
                    plate = r.plate
                    shareStatus = null
                    vaultStatus = ctx.getString(R.string.taxi_saving)
                    shot = r
                    scanning = false
                    // Outlives this screen so leaving early never drops the evidence.
                    GlobalScope.launch(Dispatchers.IO) {
                        val takenAt = System.currentTimeMillis()
                        val here = LocationHub.lastKnown(ctx)
                        val store = EvidenceStore(ctx, UUID.randomUUID().toString(), vault = true, label = "Taxi photo")
                        store.add("photo", r.jpeg, takenAt, here?.lat ?: 0.0, here?.lon ?: 0.0)
                        vaultStatus = ctx.getString(
                            if (store.flush(SupabaseApi.get(ctx)) > 0) R.string.taxi_saved_cloud else R.string.taxi_saved_local,
                        )
                    }
                }
            },
            onCancel = onDone,
        )
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.taxi_photo), style = MaterialTheme.typography.headlineLarge)
        Image(s.photo.asImageBitmap(), stringResource(R.string.cd_plate), Modifier.fillMaxWidth().height(110.dp), contentScale = ContentScale.Fit)
        Text(vaultStatus, style = MaterialTheme.typography.bodyMedium, color = Sh.Rose)
        Text(s.note, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        OutlinedTextField(
            plate, { plate = it.uppercase() }, label = { Text(stringResource(R.string.plate_edit)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sh.Rose, unfocusedBorderColor = Sh.Outline, focusedLabelColor = Sh.Rose),
        )
        PrimaryButton(stringResource(R.string.taxi_text_plate), enabled = PlateNormalizer.isAcceptable(plate)) {
            shareStatus = ctx.getString(R.string.sos_texting)
            scope.launch {
                val here = LocationHub.lastKnown(ctx)
                val who = Prefs.get(ctx).name.ifBlank { "Your contact" }
                SmsFallback.text(
                    ctx, "Taxi plate",
                    "$who is getting into vehicle ${PlateNormalizer.clean(plate)}." +
                        (here?.let { " Location: ${SmsFallback.mapLink(it.lat, it.lon)}" } ?: ""),
                    here?.lat, here?.lon,
                )
                shareStatus = ctx.getString(R.string.taxi_texted)
            }
        }
        shareStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Sh.Muted) }
        GhostButton(stringResource(R.string.taxi_another)) { shot = null }
        GhostButton(stringResource(R.string.done), onClick = onDone)
    }
}
