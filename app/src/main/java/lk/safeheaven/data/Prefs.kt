package lk.safeheaven.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import lk.safeheaven.core.PinVault
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Contact(val name: String, val phone: String)

/** App-private settings. PINs are stored only as salted PBKDF2 hashes. */
class Prefs private constructor(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("safe_heaven", Context.MODE_PRIVATE)

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit().putBoolean("onboarded", v).apply()

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()

    var phone: String
        get() = sp.getString("phone", "") ?: ""
        set(v) = sp.edit().putString("phone", v).apply()

    var contacts: List<Contact>
        get() {
            val arr = JSONArray(sp.getString("contacts", "[]"))
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Contact(o.getString("name"), o.getString("phone"))
            }
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("name", it.name).put("phone", it.phone)) }
            sp.edit().putString("contacts", arr.toString()).apply()
        }

    /** Demo Mode: allows 9999 as Duress PIN and exposes the stage tools. */
    var demoMode: Boolean
        get() = sp.getBoolean("demo_mode", false)
        set(v) = sp.edit().putBoolean("demo_mode", v).apply()

    /** Phone C on stage: ignore direct packets (hops == 0), upload only relayed ones. */
    var gatewayOnlyRelayed: Boolean
        get() = sp.getBoolean("gateway_only_relayed", false)
        set(v) = sp.edit().putBoolean("gateway_only_relayed", v).apply()

    /** Duress disguise: false = fake shutdown (default), true = "Alarm cancelled" then Home. */
    var disguiseAlarmCancelled: Boolean
        get() = sp.getBoolean("disguise_alarm_cancelled", false)
        set(v) = sp.edit().putBoolean("disguise_alarm_cancelled", v).apply()

    /** Volunteer community (asked at sign-up): alerted when another member's SOS is within 1 km. */
    var volunteer: Boolean
        get() = sp.getBoolean("volunteer", false)
        set(v) = sp.edit().putBoolean("volunteer", v).apply()

    /** Where this phone texts its SOS when it has no internet: a phone running Safe Heaven as an SMS gateway. */
    var gatewayNumber: String
        get() = sp.getString("gateway_number", "") ?: ""
        set(v) = sp.edit().putString("gateway_number", v).apply()

    /** This phone forwards SOS texts it receives from other members to the server (it needs internet). */
    var smsGateway: Boolean
        get() = sp.getBoolean("sms_gateway", false)
        set(v) = sp.edit().putBoolean("sms_gateway", v).apply()

    var bluetoothTestPassed: Boolean
        get() = sp.getBoolean("bt_test_passed", false)
        set(v) = sp.edit().putBoolean("bt_test_passed", v).apply()

    /** MAC address of the paired SafeBand wristband, null when none is paired. */
    var bandAddress: String?
        get() = sp.getString("band_address", null)
        set(v) = sp.edit().putString("band_address", v).apply()

    val deviceId: String
        get() = sp.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString("device_id", it).apply()
        }

    // ── PINs ──
    fun setPins(real: PinVault.Stored, duress: PinVault.Stored, length: Int) {
        sp.edit()
            .putString("pin_real", encode(real))
            .putString("pin_duress", encode(duress))
            .putInt("pin_length", length)
            .apply()
    }

    val realPin: PinVault.Stored? get() = sp.getString("pin_real", null)?.let(::decode)
    val duressPin: PinVault.Stored? get() = sp.getString("pin_duress", null)?.let(::decode)
    val pinLength: Int get() = sp.getInt("pin_length", 4)

    private fun encode(s: PinVault.Stored) =
        b64(s.salt) + ":" + b64(s.hash)

    private fun decode(s: String): PinVault.Stored {
        val (salt, hash) = s.split(":")
        return PinVault.Stored(unb64(salt), unb64(hash))
    }

    // ── mesh identity ──
    /**
     * This phone's permanent Bluetooth SOS id, made here on first use so even packets sent before it could register
     * carry the id it registers with (the server keeps the phone's id; relays retry held packets for 10 minutes).
     */
    var meshSenderId: Long
        @Synchronized get() = sp.getLong("mesh_sender_id", -1L).takeIf { it > 0 }
            ?: ((java.security.SecureRandom().nextInt().toLong() and 0xFFFFFFFFL).coerceAtLeast(1L))
                .also { sp.edit().putLong("mesh_sender_id", it).commit() }
        set(v) = sp.edit().putLong("mesh_sender_id", v).apply()

    var meshKeysWrapped: String?
        get() = sp.getString("mesh_keys_wrapped", null)
        set(v) = sp.edit().putString("mesh_keys_wrapped", v).apply()

    var registered: Boolean
        get() = sp.getBoolean("registered", false)
        set(v) = sp.edit().putBoolean("registered", v).apply()

    /** 24-bit monotonic counter; doubles as the AES-CTR nonce, so it must never repeat. */
    @Synchronized
    fun nextMeshCounter(): Int {
        val next = (sp.getInt("mesh_counter", 0) + 1) and 0xFFFFFF
        sp.edit().putInt("mesh_counter", next).commit()
        return next
    }

    // ── Supabase session ──
    var accessToken: String?
        get() = sp.getString("access_token", null)
        set(v) = sp.edit().putString("access_token", v).apply()
    var refreshToken: String?
        get() = sp.getString("refresh_token", null)
        set(v) = sp.edit().putString("refresh_token", v).apply()
    var tokenExpiresAtMs: Long
        get() = sp.getLong("token_expires_at", 0L)
        set(v) = sp.edit().putLong("token_expires_at", v).apply()
    var userId: String?
        get() = sp.getString("user_id", null)
        set(v) = sp.edit().putString("user_id", v).apply()

    /** Server receipt-signing public key, pinned the first time it is fetched (base64 SPKI). */
    var receiptKey: String?
        get() = sp.getString("receipt_key", null)
        set(v) = sp.edit().putString("receipt_key", v).apply()

    // ── active SOS (survives the app being closed, killed or the phone rebooting) ──
    var sosAlertId: String?
        get() = sp.getString("sos_alert_id", null)
        set(v) = sp.edit().putString("sos_alert_id", v).commit().let { }
    var sosStartMs: Long
        get() = sp.getLong("sos_start_ms", 0L)
        set(v) = sp.edit().putLong("sos_start_ms", v).commit().let { }
    var sosLogId: String?
        get() = sp.getString("sos_log_id", null)
        set(v) = sp.edit().putString("sos_log_id", v).commit().let { }
    /** Duress PIN on "I'm safe": the SOS keeps running but every screen behaves as if it stopped. */
    var sosHidden: Boolean
        get() = sp.getBoolean("sos_hidden", false)
        set(v) = sp.edit().putBoolean("sos_hidden", v).commit().let { }

    /**
     * Alerts she ended that the server has not confirmed as resolved yet ("alertId" or "alertId:tripId").
     * The guard keeps retrying, so a "safe" pressed while offline still clears the alert for havens and volunteers.
     */
    var pendingResolves: Set<String>
        get() = sp.getStringSet("pending_resolves", emptySet()).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("pending_resolves", v).commit().let { }

    /** The low-battery text went out; re-armed when charging or above 20%. */
    var lowBatteryTexted: Boolean
        get() = sp.getBoolean("low_battery_texted", false)
        set(v) = sp.edit().putBoolean("low_battery_texted", v).apply()

    // ── check-in timer ──
    var checkInDeadline: Long
        get() = sp.getLong("check_in_deadline", 0L)
        set(v) = sp.edit().putLong("check_in_deadline", v).commit().let { }
    var checkInDue: Boolean
        get() = sp.getBoolean("check_in_due", false)
        set(v) = sp.edit().putBoolean("check_in_due", v).commit().let { }

    // ── active trip / panic persistence (survives a process restart) ──
    var activeTripJson: String?
        get() = sp.getString("active_trip", null)
        set(v) = sp.edit().putString("active_trip", v).commit().let { }
    var panicStateName: String?
        get() = sp.getString("panic_state", null)
        set(v) = sp.edit().putString("panic_state", v).commit().let { }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context.applicationContext).also { instance = it }
            }

        fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
        fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    }
}
