package lk.safeheaven.sos

import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

/** Someone answering her alert: a contact on the tracking page, or a safe haven that accepted. */
data class Responder(val kind: String, val name: String, val atMs: Long)

data class NearHaven(val name: String, val type: String, val lat: Double, val lon: Double, val distanceM: Int, val open: Boolean)

/** Reads the `responders` / `nearest` lists the alerts function returns with every POST. */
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

    // Postgres sends "+00:00" offsets, which Instant.parse rejects on older Android.
    private fun parseMs(s: String) = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
