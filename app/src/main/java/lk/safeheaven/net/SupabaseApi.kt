package lk.safeheaven.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import lk.safeheaven.BuildConfig
import lk.safeheaven.data.KeyVault
import lk.safeheaven.data.Prefs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message)

/**
 * Thin Supabase client (Auth, PostgREST, Storage, Edge Functions) over OkHttp. Kept dependency-free
 * so the panic path has predictable timeouts: every call states its own deadline.
 */
class SupabaseApi private constructor(private val context: Context) {
    private val prefs = Prefs.get(context)
    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anon = BuildConfig.SUPABASE_ANON_KEY
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json".toMediaType()

    val configured: Boolean get() = base.startsWith("https://") && anon.isNotBlank()

    fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Any network that claims internet, validated or not: worth one try when an alert is at stake. */
    fun hasNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ───────────── auth (anonymous sign-in) ─────────────

    private fun storeSession(o: JSONObject) {
        prefs.accessToken = o.getString("access_token")
        prefs.refreshToken = o.optString("refresh_token")
        prefs.tokenExpiresAtMs = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        o.optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() }?.let { id ->
            // A different account has no profile on the server yet: register it again before the next call.
            if (id != prefs.userId) prefs.registered = false
            prefs.userId = id
        }
    }

    // One sign-in renewal at a time: each refresh token works once, so two renewals racing would make the
    // loser fail and (before this lock) quietly sign up a brand-new account that had no profile.
    private val tokenLock = Mutex()

    /** Returns a valid access token, refreshing when needed; signs up anew only if the session itself is dead. */
    suspend fun token(): String = tokenLock.withLock {
        withContext(Dispatchers.IO) {
            val current = prefs.accessToken
            if (current != null && prefs.tokenExpiresAtMs - System.currentTimeMillis() > 120_000) return@withContext current
            val refresh = prefs.refreshToken
            if (!refresh.isNullOrBlank()) {
                try {
                    storeSession(
                        exec(
                            Request.Builder().url("$base/auth/v1/token?grant_type=refresh_token")
                                .header("apikey", anon)
                                .post(JSONObject().put("refresh_token", refresh).toString().toRequestBody(jsonType))
                                .build(),
                        ),
                    )
                    return@withContext prefs.accessToken!!
                } catch (e: ApiException) {
                    // 400/401: the session was revoked or its token already used, so a new account is the only way on.
                    // Anything else (5xx) is passing trouble: keep this account and let the caller retry.
                    if (e.code != 400 && e.code != 401) throw e
                }
                // A plain network failure (IOException) is not caught: it propagates and the account is kept.
            }
            storeSession(
                exec(
                    Request.Builder().url("$base/auth/v1/signup")
                        .header("apikey", anon)
                        .post("{}".toRequestBody(jsonType))
                        .build(),
                ),
            )
            prefs.accessToken!!
        }
    }

    private fun exec(req: Request, client: OkHttpClient = http): JSONObject {
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw ApiException(res.code, "${req.url.encodedPath} ${res.code}: $body")
            return if (body.isBlank()) JSONObject() else if (body.trimStart().startsWith("[")) {
                JSONObject().put("items", JSONArray(body))
            } else JSONObject(body)
        }
    }

    private suspend fun authed(builder: Request.Builder): Request.Builder =
        builder.header("apikey", anon).header("Authorization", "Bearer ${token()}")

    private suspend fun function(name: String, payload: JSONObject, timeoutMs: Long = 20_000): JSONObject =
        withContext(Dispatchers.IO) {
            val client = http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
            exec(
                authed(Request.Builder().url("$base/functions/v1/$name"))
                    .post(payload.toString().toRequestBody(jsonType)).build(),
                client,
            )
        }

    // ───────────── registration ─────────────

    suspend fun register(): Long {
        val key = KeyVault.meshKeyMaterial(prefs)
        val contacts = JSONArray()
        prefs.contacts.forEachIndexed { i, c ->
            contacts.put(JSONObject().put("name", c.name).put("phone", c.phone).put("priority", i + 1))
        }
        val payload = JSONObject()
            .put("name", prefs.name)
            .put("phone", prefs.phone)
            .put("mesh_key", Prefs.b64(key))
            .put("contacts", contacts)
        payload.put("mesh_sender_id", prefs.meshSenderId) // the id it broadcasts with; the server keeps it
        val res = function("register", payload)
        val id = res.getLong("mesh_sender_id")
        prefs.meshSenderId = id
        prefs.registered = true
        return id
    }

    suspend fun ensureRegistered() {
        if (configured && !prefs.registered) register()
    }

    // ───────────── trips ─────────────

    suspend fun uploadPlatePhoto(tripId: String, jpeg: ByteArray): String = withContext(Dispatchers.IO) {
        val uid = prefs.userId ?: token().let { prefs.userId!! }
        val path = "$uid/$tripId.jpg"
        exec(
            authed(Request.Builder().url("$base/storage/v1/object/plate-photos/$path"))
                .post(jpeg.toRequestBody("image/jpeg".toMediaType())).build(),
        )
        path
    }

    suspend fun insertTrip(
        tripId: String,
        plate: String,
        photoPath: String?,
        destLat: Double,
        destLon: Double,
        polyline: String,
        etaIso: String,
    ) = withContext(Dispatchers.IO) {
        val row = JSONObject()
            .put("id", tripId)
            .put("user_id", prefs.userId)
            .put("plate", plate)
            .put("plate_photo_path", photoPath ?: JSONObject.NULL)
            .put("destination", "SRID=4326;POINT($destLon $destLat)")
            .put("route_polyline", polyline)
            .put("eta", etaIso)
            .put("status", "active")
        exec(
            authed(Request.Builder().url("$base/rest/v1/trips"))
                .header("Prefer", "return=minimal")
                .post(row.toString().toRequestBody(jsonType)).build(),
        )
    }

    suspend fun setTripStatus(tripId: String, status: String) = withContext(Dispatchers.IO) {
        exec(
            authed(Request.Builder().url("$base/rest/v1/trips?id=eq.$tripId"))
                .header("Prefer", "return=minimal")
                .patch(JSONObject().put("status", status).toString().toRequestBody(jsonType)).build(),
        )
    }

    suspend fun notifyContacts(type: String, plate: String?, lat: Double?, lon: Double?) {
        val p = JSONObject().put("type", type)
        plate?.let { p.put("plate", it) }
        if (lat != null && lon != null) p.put("lat", lat).put("lon", lon)
        function("notify", p)
    }

    // ───────────── panic ─────────────

    /** One POST /alerts attempt bounded by [timeoutMs] (the panic path uses 5 s x 2). */
    suspend fun postAlert(payload: JSONObject, timeoutMs: Long): JSONObject =
        function("alerts", payload, timeoutMs)

    suspend fun uploadEvidence(headers: Map<String, String>, bytes: ByteArray): JSONObject =
        withContext(Dispatchers.IO) {
            val b = authed(Request.Builder().url("$base/functions/v1/evidence"))
            headers.forEach { (k, v) -> b.header(k, v) }
            exec(b.post(bytes.toRequestBody("application/octet-stream".toMediaType())).build())
        }

    /** Base64 SPKI of the key the server signs evidence receipts with; null when signing is not set up. */
    suspend fun receiptKey(): String? = withContext(Dispatchers.IO) {
        exec(authed(Request.Builder().url("$base/functions/v1/evidence")).get().build())
            .optString("spki").takeIf { it.isNotBlank() && it != "null" }
    }

    // ───────────── cloud restore ─────────────

    /** This account's evidence, or with a recovery [code] the evidence and circle of the account that made it. */
    suspend fun restore(code: String?): JSONObject =
        function("restore", JSONObject().apply { code?.let { put("code", it) } }, 60_000)

    /** A new recovery code for this account; the previous one stops working. */
    suspend fun newRecoveryCode(): String = function("restore", JSONObject().put("new_code", true)).getString("code")

    /** Downloads one evidence file from a signed link the restore function returned. */
    suspend fun download(url: String): ByteArray = withContext(Dispatchers.IO) {
        val full = if (url.startsWith("/")) "$base/storage/v1$url" else url
        require(full.startsWith("$base/")) { "unexpected download host" } // only ever our own storage
        http.newCall(Request.Builder().url(full).build()).execute().use { res ->
            if (!res.isSuccessful) throw ApiException(res.code, "download ${res.code}")
            res.body?.bytes() ?: ByteArray(0)
        }
    }

    // ───────────── volunteer community ─────────────

    /**
     * Shares her rough position as a volunteer (and [pushToken], where the server pushes an SOS nearby); returns
     * open SOS alerts within 1 km and the community size.
     */
    suspend fun volunteerPing(lat: Double, lon: Double, pushToken: String? = null): JSONObject =
        function("volunteer", JSONObject().put("lat", lat).put("lon", lon).apply { pushToken?.let { put("push_token", it) } }, 10_000)

    /** "I'm on my way": the person in danger sees her first name on the SOS screen. */
    suspend fun volunteerRespond(ref: String): JSONObject =
        function("volunteer", JSONObject().put("ref", ref).put("respond", true), 10_000)

    suspend fun volunteerLeave(): JSONObject = function("volunteer", JSONObject().put("off", true), 10_000)

    /** Relay path: no user session needed, the packet's HMAC authenticates it. */
    /** [via] "sms" when the packet arrived as a text at this gateway phone, so the alert is marked as SMS-sourced. */
    suspend fun meshRelay(packet: ByteArray, timeoutMs: Long = 4_000, via: String? = null): JSONObject = withContext(Dispatchers.IO) {
        val client = http.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        val req = Request.Builder().url("$base/functions/v1/mesh-relay")
            .header("apikey", anon)
            .header("Authorization", "Bearer $anon")
            .header("X-Device-Id", prefs.deviceId)
        via?.let { req.header("X-Relay-Via", it) }
        exec(req.post(packet.toRequestBody("application/octet-stream".toMediaType())).build(), client)
    }

    companion object {
        @Volatile private var instance: SupabaseApi? = null
        fun get(context: Context): SupabaseApi =
            instance ?: synchronized(this) {
                instance ?: SupabaseApi(context.applicationContext).also { instance = it }
            }
    }
}
