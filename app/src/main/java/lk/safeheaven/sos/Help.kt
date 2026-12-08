package lk.safeheaven.sos

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

/** Someone answering her alert: a contact on the tracking page, or a safe haven that accepted. */
data class Responder(val kind: String, val name: String, val atMs: Long)

/**
 * Another member's open SOS near this volunteer. [id] is an opaque per-volunteer ref, never the alert id; the
 * position is ~100 m rough until this volunteer answers "I'm on my way" ([exact]).
 */
data class NearbySos(val id: String, val lat: Double, val lon: Double, val distanceM: Int, val startedMs: Long, val exact: Boolean)

data class NearHaven(val name: String, val type: String, val lat: Double, val lon: Double, val distanceM: Int, val open: Boolean)

/** Reads the `responders` / `nearest` lists the alerts function returns, and the volunteer function's `alerts`. */
object Help {
    fun responders(o: JSONObject): List<Responder> = o.optJSONArray("responders").objects().map {
        Responder(it.optString("kind"), it.optString("name"), parseMs(it.optString("at")))
    }

    fun havens(o: JSONObject): List<NearHaven> = o.optJSONArray("nearest").objects().map {
        NearHaven(
            it.optString("name"), it.optString("type"), it.optDouble("lat"), it.optDouble("lon"),
            it.optInt("distance_m"), it.optBoolean("open"),
        )
    }

    /** Open SOS alerts near a volunteer, from the volunteer function. */
    fun nearbySos(o: JSONObject): List<NearbySos> = o.optJSONArray("alerts").objects().map {
        NearbySos(
            it.optString("ref"), it.optDouble("lat"), it.optDouble("lon"), it.optInt("distance_m"),
            parseMs(it.optString("started_at")), it.optBoolean("exact"),
        )
    }.filter { it.id.isNotBlank() }

    // Postgres sends "+00:00" offsets, which Instant.parse rejects on older Android.
    private fun parseMs(s: String) = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
