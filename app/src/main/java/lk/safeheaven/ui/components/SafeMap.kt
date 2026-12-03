package lk.safeheaven.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import lk.safeheaven.core.LatLng
import lk.safeheaven.ui.theme.Sh
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * Keyless OpenStreetMap view tinted to the Midnight Rose palette: planned [route] in rose, her
 * position ([me]) as a rose dot, the [destination] as a lavender dot, havens ([extra]) as mint dots. Fits everything once, then
 * follows [me] when [follow] is set. Tiles are cached, so a route seen once still shows offline.
 */
@Composable
fun SafeMap(
    modifier: Modifier = Modifier,
    route: List<LatLng> = emptyList(),
    me: LatLng?,
    destination: LatLng? = null,
    follow: Boolean = false,
    /** Extra mint dots, e.g. the nearest safe havens. */
    extra: List<LatLng> = emptyList(),
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val border = with(LocalDensity.current) { 48.dp.roundToPx() }
    val dotPx = with(LocalDensity.current) { 18.dp.roundToPx() }
    var fitted by remember { mutableStateOf(false) }

    val map = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            setMinZoomLevel(4.0)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            overlayManager.tilesOverlay.setColorFilter(plumNight())
            overlayManager.tilesOverlay.setLoadingBackgroundColor(Sh.Surface.toArgb())
            overlayManager.tilesOverlay.setLoadingLineColor(Sh.Outline.toArgb())
            controller.setZoom(15.0)
        }
    }
    val line = remember {
        Polyline(map).apply {
            outlinePaint.color = Sh.Rose.toArgb()
            outlinePaint.strokeWidth = dotPx * 0.55f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            setOnClickListener { _, _, _ -> true }
        }
    }
    val destDot = remember { dotMarker(map, Sh.Lavender, dotPx) }
    val meDot = remember { dotMarker(map, Sh.Rose, dotPx) }
    val extraDots = remember { mutableListOf<Marker>() }
    remember {
        map.overlays.addAll(listOf(line, destDot, meDot, CopyrightOverlay(ctx).apply { setTextColor(Sh.Muted.toArgb()) }))
    }

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) map.onResume()
            if (e == Lifecycle.Event.ON_PAUSE) map.onPause()
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            map.onDetach()
        }
    }

    AndroidView({ map }, modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) { m ->
        val pts = route.map { GeoPoint(it.lat, it.lon) }
        line.setPoints(pts)
        destination?.let { destDot.position = GeoPoint(it.lat, it.lon) }
        destDot.isEnabled = destination != null
        me?.let { meDot.position = GeoPoint(it.lat, it.lon) }
        meDot.isEnabled = me != null
        m.overlays.removeAll(extraDots)
        extraDots.clear()
        extra.forEach { p ->
            extraDots += dotMarker(m, Sh.Mint, dotPx).apply { position = GeoPoint(p.lat, p.lon); isEnabled = true }
        }
        m.overlays.addAll(m.overlays.size - 1, extraDots) // keep the attribution on top

        val all = pts + listOfNotNull(me, destination).map { GeoPoint(it.lat, it.lon) }
        if (!fitted && all.isNotEmpty()) {
            fitted = true
            val fit = {
                if (all.size == 1) {
                    m.controller.setZoom(16.5)
                    m.controller.setCenter(all[0])
                } else {
                    m.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(all), false, border)
                }
            }
            if (m.width > 0) fit() else m.addOnFirstLayoutListener { _, _, _, _, _ -> fit() }
        } else if (follow && me != null) {
            m.controller.animateTo(GeoPoint(me.lat, me.lon))
        }
        m.invalidate()
    }
}

private fun dotMarker(map: MapView, color: Color, px: Int) = Marker(map).apply {
    setIcon(
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color.toArgb())
            setStroke((px / 5).coerceAtLeast(2), Color.White.toArgb())
            setSize(px, px)
        },
    )
    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    setInfoWindow(null)
    setOnMarkerClickListener { _, _ -> true }
    isEnabled = false
}

/** Night map: desaturate, invert (light streets become dark), then tint toward plum and lavender. */
private fun plumNight(): ColorMatrixColorFilter {
    val m = ColorMatrix().apply { setSaturation(0.15f) }
    m.postConcat(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
    m.postConcat(ColorMatrix(floatArrayOf(0.80f, 0f, 0f, 0f, 18f, 0f, 0.66f, 0f, 0f, 8f, 0f, 0f, 0.86f, 0f, 26f, 0f, 0f, 0f, 1f, 0f)))
    return ColorMatrixColorFilter(m)
}
