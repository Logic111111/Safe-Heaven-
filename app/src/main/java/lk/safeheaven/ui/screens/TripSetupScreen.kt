package lk.safeheaven.ui.screens

import android.graphics.Bitmap
import android.location.Geocoder
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.AspectRatio
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.res.stringResource
import lk.safeheaven.R
import lk.safeheaven.core.PanicState
import lk.safeheaven.core.EvidenceChain
import lk.safeheaven.core.Geo
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.PlateNormalizer
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.RouteClient
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.ocr.ImageUtil
import lk.safeheaven.ocr.PlateScanner
import lk.safeheaven.trip.Gpx
import lk.safeheaven.trip.LocationHub
import lk.safeheaven.trip.ReplayController
import lk.safeheaven.trip.SmsFallback
import lk.safeheaven.trip.TripBus
import lk.safeheaven.trip.TripService
import lk.safeheaven.trip.TripSession
import lk.safeheaven.ui.components.GhostButton
import lk.safeheaven.ui.components.PrimaryButton
import lk.safeheaven.ui.components.SafeMap
import lk.safeheaven.ui.components.ShCard
import lk.safeheaven.ui.theme.Sh
import java.io.File
import java.util.UUID

@Composable
fun TripSetupScreen(onStarted: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var jpeg by remember { mutableStateOf<ByteArray?>(null) }
    var plate by remember { mutableStateOf("") }
    var ocrNote by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var dest by remember { mutableStateOf("") }
    // Destination dropped on the map; typing a new destination clears it.
    var picked by remember { mutableStateOf<LatLng?>(null) }
    var picking by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<LatLng?>(null) }
    var starting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (photo == null) {
        CameraStage(
            scanning = scanning,
            onCaptured = { bmp ->
                scanning = true
                scope.launch {
                    val shot = readPlate(ctx, bmp)
                    jpeg = shot.jpeg
                    plate = shot.plate
                    ocrNote = shot.note
                    photo = shot.photo
                    scanning = false
                }
            },
            onCancel = onCancel,
        )
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.setup_confirm), style = MaterialTheme.typography.headlineLarge)
        Image(photo!!.asImageBitmap(), stringResource(R.string.cd_plate), Modifier.fillMaxWidth().height(110.dp), contentScale = ContentScale.Fit)
        Text(ocrNote, style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        OutlinedTextField(
            plate, { plate = it.uppercase() }, label = { Text(stringResource(R.string.plate_edit)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sh.Rose, unfocusedBorderColor = Sh.Outline, focusedLabelColor = Sh.Rose),
        )
        if (ReplayController.enabled) {
            ShCard {
                Text(stringResource(R.string.setup_test_route), style = MaterialTheme.typography.titleMedium, color = Sh.Gold)
                Text(stringResource(R.string.setup_test_route_body, ReplayController.scenario.label), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
            }
        } else {
            OutlinedTextField(
                dest, { dest = it; picked = null }, label = { Text(stringResource(R.string.setup_dest)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sh.Rose, unfocusedBorderColor = Sh.Outline, focusedLabelColor = Sh.Rose),
            )
            GhostButton(stringResource(if (picking) R.string.setup_pick_done else R.string.setup_pick_map)) { picking = !picking }
            if (picking) {
                LaunchedEffect(Unit) { if (here == null) here = LocationHub.lastKnown(ctx)?.let { LatLng(it.lat, it.lon) } }
                Text(stringResource(R.string.setup_pick_hint), style = MaterialTheme.typography.bodyMedium, color = Sh.Muted)
                SafeMap(Modifier.height(300.dp), me = here, destination = picked, onTap = { p ->
                    picked = p
                    dest = "%.5f, %.5f".format(java.util.Locale.US, p.lat, p.lon)
                    scope.launch { placeName(ctx, p)?.let { if (picked == p) dest = it } }
                })
            }
        }
        error?.let { Text(it, color = Sh.Danger, style = MaterialTheme.typography.bodyMedium) }
        PrimaryButton(
            stringResource(if (starting) R.string.setup_starting else R.string.setup_start),
            enabled = !starting && PlateNormalizer.isAcceptable(plate) && (ReplayController.enabled || dest.isNotBlank()),
        ) {
            starting = true; error = null
            scope.launch {
                runCatching { startTrip(ctx, PlateNormalizer.clean(plate), jpeg!!, dest, picked) }
                    .onSuccess {
                        // Give the service a moment to leave IDLE before the active screen appears.
                        withTimeoutOrNull(3_000) { TripBus.state.first { it != PanicState.IDLE } }
                        onStarted()
                    }
                    .onFailure { error = it.message ?: ctx.getString(R.string.setup_cant_start); starting = false }
            }
        }
        GhostButton(stringResource(R.string.setup_retake)) { photo = null; plate = ""; ocrNote = "" }
        GhostButton(stringResource(R.string.cancel), onClick = onCancel)
    }
}

/** Route fetch, Supabase upload, "Trip started" text, then TripService (activity is on screen). */
private suspend fun startTrip(ctx: android.content.Context, plateClean: String, jpeg: ByteArray, destInput: String, pin: LatLng?) {
    val prefs = Prefs.get(ctx)
    val api = SupabaseApi.get(ctx)
    val tripId = UUID.randomUUID().toString()

    val destination: LatLng
    val label: String
    val polyline: String
    val eta: Long
    var turns = emptyList<lk.safeheaven.core.Maneuver>()
    if (ReplayController.enabled) {
        ReplayController.load(ctx)
        val planned = ReplayController.plannedRoute()
        destination = LatLng(planned.last().lat, planned.last().lon)
        label = "Bambalapitiya (test route)"
        polyline = Geo.encodePolyline(Gpx.toLatLng(planned))
        eta = ReplayController.plannedEtaSeconds()
    } else {
        destination = pin ?: resolveDestination(ctx, destInput) ?: error(ctx.getString(R.string.setup_no_dest))
        label = destInput
        val here = LocationHub.lastKnown(ctx) ?: error(ctx.getString(R.string.setup_no_gps))
        val route = RouteClient.fetch(LatLng(here.lat, here.lon), destination)
        polyline = route.polyline
        eta = route.etaSeconds
        turns = route.maneuvers
    }

    // Plate photo = evidence item h0.
    val photoFile = withContext(Dispatchers.IO) {
        File(ctx.filesDir, "trips/$tripId").apply { mkdirs() }.resolve("plate.jpg").also { it.writeBytes(jpeg) }
    }
    val h0 = EvidenceChain.hex(EvidenceChain.h0(jpeg))
    val session = TripSession(
        tripId = tripId, plate = plateClean, photoPath = photoFile.absolutePath, h0Hex = h0,
        destination = destination, destinationLabel = label, polyline = polyline, etaSeconds = eta,
        startMs = System.currentTimeMillis(), maneuvers = turns,
    )

    // Upload { plate, photo, route_polyline, eta } and notify contacts. Offline is non-fatal.
    if (api.configured && api.isOnline()) {
        runCatching {
            api.ensureRegistered()
            val path = api.uploadPlatePhoto(tripId, jpeg)
            api.insertTrip(
                tripId, plateClean, path, destination.lat, destination.lon, polyline,
                java.time.Instant.now().plusSeconds(eta).toString(),
            )
            TripBus.log("trip uploaded")
        }.onFailure {
            TripBus.log("trip upload failed: ${it.message}")
            withContext(Dispatchers.Main) { Toast.makeText(ctx, ctx.getString(R.string.setup_offline), Toast.LENGTH_LONG).show() }
        }
    }
    // Contacts hear about the trip from her own phone, online or not.
    val here = LocationHub.lastKnown(ctx)
    SmsFallback.text(
        ctx, "Trip started",
        "${prefs.name.ifBlank { "Your contact" }} started a trip in vehicle $plateClean." +
            (here?.let { " Current location: ${SmsFallback.mapLink(it.lat, it.lon)}" } ?: ""),
        here?.lat, here?.lon,
    )
    TripService.start(ctx, session)
}

/** Street address for a dropped pin, or null offline. */
@Suppress("DEPRECATION")
private suspend fun placeName(ctx: android.content.Context, p: LatLng): String? = withContext(Dispatchers.IO) {
    runCatching { Geocoder(ctx).getFromLocation(p.lat, p.lon, 1)?.firstOrNull()?.getAddressLine(0) }.getOrNull()
}

@Suppress("DEPRECATION")
private suspend fun resolveDestination(ctx: android.content.Context, input: String): LatLng? {
    Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*$""").matchEntire(input)?.let {
        return LatLng(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
    }
    return withContext(Dispatchers.IO) {
        runCatching {
            Geocoder(ctx).getFromLocationName(input, 1)?.firstOrNull()?.let { LatLng(it.latitude, it.longitude) }
        }.getOrNull()
    }
}

internal class PlateShot(val photo: Bitmap, val jpeg: ByteArray, val plate: String, val note: String)

/** Crops to the guide frame, encodes the JPEG and runs offline plate OCR. Used by Trip Guard and Taxi Photo. */
internal suspend fun readPlate(ctx: android.content.Context, bmp: Bitmap): PlateShot {
    val cropped = ImageUtil.cropToGuide(bmp)
    val jpeg = withContext(Dispatchers.Default) { ImageUtil.toJpeg(cropped) }
    return runCatching { PlateScanner.scan(cropped) }.fold(
        onSuccess = { s ->
            if (s.result.plate != null) {
                PlateShot(
                    cropped, jpeg, s.result.display ?: PlateNormalizer.display(s.result.candidate),
                    ctx.getString(R.string.ocr_read, s.rawText.replace('\n', ' ').trim()),
                )
            } else {
                PlateShot(cropped, jpeg, "", ctx.getString(R.string.ocr_invalid))
            }
        },
        onFailure = { PlateShot(cropped, jpeg, "", ctx.getString(R.string.ocr_failed, it.message.orEmpty())) },
    )
}

@Composable
internal fun CameraStage(scanning: Boolean, onCaptured: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val capture = remember {
        ImageCapture.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.scan_title), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.scan_body), style = MaterialTheme.typography.bodySmall, color = Sh.Muted)
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }.also { pv ->
                        val future = ProcessCameraProvider.getInstance(c)
                        future.addListener({
                            val provider = future.get()
                            val preview = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
                                .also { it.setSurfaceProvider(pv.surfaceProvider) }
                            provider.unbindAll()
                            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        }, ContextCompat.getMainExecutor(c))
                    }
                },
            )
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width * ImageUtil.GUIDE_WIDTH
                val h = size.height * ImageUtil.GUIDE_HEIGHT
                val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
                drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset.Zero, Size(size.width, tl.y))
                drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset(0f, tl.y + h), Size(size.width, size.height - tl.y - h))
                drawRoundRect(Sh.Rose, tl, Size(w, h), CornerRadius(16f, 16f), Stroke(width = 5f))
            }
        }
        PrimaryButton(stringResource(if (scanning) R.string.scan_reading else R.string.scan_capture), enabled = !scanning) {
            capture.takePicture(
                ContextCompat.getMainExecutor(ctx),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bmp = ImageUtil.upright(image)
                        image.close()
                        onCaptured(bmp)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        Toast.makeText(ctx, ctx.getString(R.string.scan_failed, exception.message.orEmpty()), Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        GhostButton(stringResource(R.string.cancel), onClick = onCancel)
    }
}
