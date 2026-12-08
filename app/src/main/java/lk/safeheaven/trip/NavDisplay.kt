package lk.safeheaven.trip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import androidx.compose.ui.graphics.toArgb
import lk.safeheaven.R
import lk.safeheaven.core.LatLng
import lk.safeheaven.core.Maneuver
import lk.safeheaven.ui.theme.Sh
import java.util.Date
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turn text, distances, arrival time and a small route picture, shared by the trip screen and the trip notification. */
object NavDisplay {
    fun instruction(ctx: Context, m: Maneuver?): String {
        if (m == null) return ctx.getString(R.string.nav_follow)
        if (m.type == "arrive") return ctx.getString(R.string.nav_arrive)
        val action = ctx.getString(
            when {
                m.type == "roundabout" || m.type == "rotary" -> R.string.nav_roundabout
                m.modifier == "uturn" -> R.string.nav_uturn
                m.modifier == "sharp left" -> R.string.nav_sharp_left
                m.modifier == "sharp right" -> R.string.nav_sharp_right
                m.modifier == "slight left" -> R.string.nav_slight_left
                m.modifier == "slight right" -> R.string.nav_slight_right
                m.modifier == "left" -> R.string.nav_left
                m.modifier == "right" -> R.string.nav_right
                else -> R.string.nav_straight
            },
        )
        return if (m.road.isBlank()) action else ctx.getString(R.string.nav_onto, action, m.road)
    }

    fun distance(ctx: Context, metres: Double): String =
        if (metres >= 1000) ctx.getString(R.string.nav_km, metres / 1000) else ctx.getString(R.string.nav_m, (metres / 10).roundToInt() * 10)

    /** Wall-clock arrival in the phone's 12/24 h format. */
    fun arrivalClock(ctx: Context, secondsLeft: Long): String =
        DateFormat.getTimeFormat(ctx).format(Date(System.currentTimeMillis() + secondsLeft * 1000))

    /**
     * The route as a picture (no map tiles, so it works offline): the part already driven dimmed, the rest in
     * rose, her position as a dot and the destination in lavender. [segment] is where she is snapped on the route.
     */
    fun sketch(route: List<LatLng>, here: LatLng?, segment: Int, w: Int = 640, h: Int = 320): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Sh.Surface.toArgb()
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 28f, 28f, paint)
        val pts = route.ifEmpty { listOfNotNull(here) }
        if (pts.isEmpty()) return bmp

        val all = pts + listOfNotNull(here)
        val kx = cos(Math.toRadians(all.first().lat))
        val minX = all.minOf { it.lon * kx }; val maxX = all.maxOf { it.lon * kx }
        val minY = all.minOf { it.lat }; val maxY = all.maxOf { it.lat }
        val pad = 34f
        val scale = min((w - 2 * pad) / max(maxX - minX, 1e-5), (h - 2 * pad) / max(maxY - minY, 1e-5)).toFloat()
        val ox = (w - (maxX - minX).toFloat() * scale) / 2
        val oy = (h - (maxY - minY).toFloat() * scale) / 2
        fun x(p: LatLng) = ox + ((p.lon * kx - minX).toFloat() * scale)
        fun y(p: LatLng) = h - (oy + ((p.lat - minY).toFloat() * scale)) // north up

        fun line(points: List<LatLng>, color: Int, width: Float) {
            if (points.size < 2) return
            val path = Path().apply { moveTo(x(points[0]), y(points[0])); points.drop(1).forEach { lineTo(x(it), y(it)) } }
            paint.style = Paint.Style.STROKE; paint.strokeWidth = width; paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND; paint.color = color
            c.drawPath(path, paint)
        }
        fun dot(p: LatLng, color: Int, r: Float) {
            paint.style = Paint.Style.FILL; paint.color = android.graphics.Color.WHITE
            c.drawCircle(x(p), y(p), r + 4f, paint)
            paint.color = color
            c.drawCircle(x(p), y(p), r, paint)
        }

        val split = segment.coerceIn(0, max(0, pts.size - 2))
        val done = pts.take(split + 1) + listOfNotNull(here)
        val left = listOfNotNull(here) + pts.drop(split + 1)
        line(done, Sh.Outline.toArgb(), 12f)
        line(if (here == null) pts else left, Sh.Rose.toArgb(), 14f)
        dot(pts.last(), Sh.Lavender.toArgb(), 12f)
        here?.let { dot(it, Sh.Rose.toArgb(), 13f) }
        return bmp
    }
}
