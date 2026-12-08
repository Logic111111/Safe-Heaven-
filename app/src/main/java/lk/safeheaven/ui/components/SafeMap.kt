package lk.safeheaven.ui.components

import android.annotation.SuppressLint
import android.graphics.Paint
import android.view.MotionEvent
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

/**
 * Keyless OpenStreetMap map in its own clear colours: planned [route] in rose with a white edge, her
 * position ([me]) as a rose dot inside a circle of GPS uncertainty ([meAccuracyM]), the [destination] in violet
 * and havens ([extra]) in green. Fits everything once, then follows [me] when [follow] is set. Tiles are cached,
 * so a route seen once still shows offline.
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
    /** Tap or long-press on the map, e.g. to drop a destination pin. */
    onTap: ((LatLng) -> Unit)? = null,
    /** GPS uncertainty around [me] in metres; drawn as a soft circle so the dot never looks more exact than it is. */
    meAccuracyM: Float? = null,
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val border = with(LocalDensity.current) { 48.dp.roundToPx() }
    val dotPx = with(LocalDensity.current) { 18.dp.roundToPx() }
    var fitted by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onTap)

    val map = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            setMinZoomLevel(4.0)
            setMaxZoomLevel(19.0) // the most OpenStreetMap's standard tiles offer
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            overlayManager.tilesOverlay.setLoadingBackgroundColor(LOADING.toArgb())
            overlayManager.tilesOverlay.setLoadingLineColor(LOADING.toArgb())
            controller.setZoom(15.0)
            // Inside a scrolling screen, a drag on the map pans the map instead of scrolling the page.
            @SuppressLint("ClickableViewAccessibility")
            setOnTouchListener { v, e ->
                if (e.action == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    val casing = remember { routeLine(map, Color.White, dotPx * 0.85f) }
    val line = remember { routeLine(map, Sh.RoseDeep, dotPx * 0.5f) }
    val halo = remember {
        Polygon(map).apply {
            fillPaint.color = Sh.Rose.copy(alpha = 0.16f).toArgb()
            outlinePaint.color = Sh.RoseDeep.copy(alpha = 0.45f).toArgb()
            outlinePaint.strokeWidth = 2f
            setOnClickListener { _, _, _ -> false }
            isEnabled = false
        }
    }
    val destDot = remember { dotMarker(map, VIOLET, dotPx) }
    val meDot = remember { dotMarker(map, Sh.RoseDeep, dotPx) }
    val extraDots = remember { mutableListOf<Marker>() }
    remember {
        // Bottom-most, so dots and attribution stay on top; consumes taps only when a handler is set.
        map.overlays.add(
            MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = tap?.invoke(LatLng(p.latitude, p.longitude)) != null
                override fun longPressHelper(p: GeoPoint): Boolean = singleTapConfirmedHelper(p)
            }),
        )
        map.overlays.addAll(listOf(casing, line, halo, destDot, meDot, CopyrightOverlay(ctx).apply { setTextColor(INK.toArgb()) }))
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
        casing.setPoints(pts)
        line.setPoints(pts)
        destination?.let { destDot.position = GeoPoint(it.lat, it.lon) }
        destDot.isEnabled = destination != null
        me?.let { meDot.position = GeoPoint(it.lat, it.lon) }
        meDot.isEnabled = me != null
        val acc = meAccuracyM?.takeIf { it > 0f }
        if (me != null && acc != null) halo.setPoints(Polygon.pointsAsCircle(GeoPoint(me.lat, me.lon), acc.toDouble()))
        halo.isEnabled = me != null && acc != null
        m.overlays.removeAll(extraDots)
        extraDots.clear()
        extra.forEach { p ->
            extraDots += dotMarker(m, GREEN, dotPx).apply { position = GeoPoint(p.lat, p.lon); isEnabled = true }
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

private fun routeLine(map: MapView, color: Color, width: Float) = Polyline(map).apply {
    outlinePaint.color = color.toArgb()
    outlinePaint.strokeWidth = width
    outlinePaint.strokeCap = Paint.Cap.ROUND
    outlinePaint.strokeJoin = Paint.Join.ROUND
    setOnClickListener { _, _, _ -> true }
}

// Deeper shades of the app palette that stay readable on a light map.
private val VIOLET = Color(0xFF6E4FD6)
private val GREEN = Color(0xFF18966C)
private val INK = Color(0xFF4A4458)
private val LOADING = Color(0xFFF2EFEA)
