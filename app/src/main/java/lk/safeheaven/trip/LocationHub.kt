package lk.safeheaven.trip

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await
import lk.safeheaven.core.Fix
import lk.safeheaven.core.FixFilter

/**
 * Single source of location fixes for the whole app. Real GPS (FusedLocationProviderClient,
 * 5 s cadence) and the debug GPX replay produce the same [Fix] type into the same flow, so the
 * route watcher, panic trail and mesh packets cannot tell them apart.
 */
object LocationHub {
    const val INTERVAL_MS = 5_000L

    fun fixes(context: Context): Flow<Fix> =
        if (ReplayController.enabled) replay() else gps(context.applicationContext)

    @SuppressLint("MissingPermission")
    private fun gps(context: Context): Flow<Fix> = callbackFlow {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(INTERVAL_MS)
            .setGranularity(Granularity.GRANULARITY_FINE) // never a coarse (network-only) position
            .setWaitForAccurateLocation(false)
            .build()
        // Drops cell-tower guesses and impossible jumps before the map, trail or route check sees them.
        val filter = FixFilter()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let {
                    val fix = Fix(it.latitude, it.longitude, System.currentTimeMillis(), it.accuracy, it.speed)
                    if (filter.accept(fix)) trySend(fix)
                }
            }
        }
        client.requestLocationUpdates(request, cb, Looper.getMainLooper())
        awaitClose { client.removeLocationUpdates(cb) }
    }

    /** Virtual timestamps advance at GPX pace; wall-clock delay is divided by the replay speed. */
    private fun replay(): Flow<Fix> = flow {
        val track = ReplayController.driveTrack()
        val start = System.currentTimeMillis()
        var prev = 0L
        for (p in track) {
            val wait = ((p.offsetMs - prev) / ReplayController.speed).toLong().coerceAtLeast(0)
            if (wait > 0) delay(wait)
            prev = p.offsetMs
            emit(Fix(p.lat, p.lon, start + p.offsetMs, 5f, 10f))
        }
        // Hold the last point so the stationary rule and panic trail keep receiving fixes.
        var t = prev
        while (true) {
            delay((INTERVAL_MS / ReplayController.speed).toLong().coerceAtLeast(200))
            t += INTERVAL_MS
            val last = track.last()
            emit(Fix(last.lat, last.lon, start + t, 5f, 0f))
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun lastKnown(context: Context): Fix? {
        if (ReplayController.enabled) {
            val p = ReplayController.driveTrack().first()
            return Fix(p.lat, p.lon, System.currentTimeMillis())
        }
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        // A fresh GPS fix (no cached position older than 10 s), else the phone's last known one as a fallback.
        val fresh = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setMaxUpdateAgeMillis(10_000)
            .setDurationMillis(15_000)
            .build()
        val loc = runCatching {
            client.getCurrentLocation(fresh, null).await() ?: client.lastLocation.await()
        }.getOrNull() ?: return null
        // The fix's own time, so a stale fallback position is seen as stale (e.g. by the arrival check).
        return Fix(loc.latitude, loc.longitude, loc.time, loc.accuracy, loc.speed)
    }

    /** Cheap position for volunteer matching: a cached fix under 5 min old, else one balanced-power fix (no GPS warm-up). */
    @SuppressLint("MissingPermission")
    suspend fun rough(context: Context): Fix? {
        if (ReplayController.enabled) return lastKnown(context)
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        val loc = runCatching {
            client.lastLocation.await()?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }
                ?: client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null).await()
        }.getOrNull() ?: return null
        return Fix(loc.latitude, loc.longitude, System.currentTimeMillis(), loc.accuracy, loc.speed)
    }
}
