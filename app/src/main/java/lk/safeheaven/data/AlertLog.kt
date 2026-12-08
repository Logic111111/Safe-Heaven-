package lk.safeheaven.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Local history of every alert and text the phone sent, with each contact's SMS result. It is also the
 * outbox: the message [Entry.body] and each contact's attempts are kept so failed texts can be sent again.
 */
object AlertLog {
    data class ContactStatus(
        val name: String, val phone: String, val status: String,
        val attempts: Int = 1, val lastTryMs: Long = 0L,
    )
    data class Entry(
        val id: String, val kind: String, val timeMs: Long, val lat: Double?, val lon: Double?,
        val havens: Int?, val contacts: List<ContactStatus>, val body: String? = null,
    )

    const val SENDING = "Sending…"
    const val SENT = "Sent"
    /** The carrier's delivery report came back: the text reached the contact's phone. */
    const val DELIVERED = "Delivered"
    private const val MAX = 100

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries
    private var file: File? = null

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.applicationContext.filesDir, "alerts.json")
        file = f
        _entries.value = runCatching { parse(f.readText()) }.getOrDefault(emptyList())
    }

    fun get(id: String?): Entry? = _entries.value.firstOrNull { it.id == id }

    @Synchronized
    fun add(ctx: Context, kind: String, lat: Double?, lon: Double?, contacts: List<Contact>, body: String? = null): String {
        init(ctx)
        val now = System.currentTimeMillis()
        val e = Entry(
            UUID.randomUUID().toString(), kind, now, lat, lon, null,
            contacts.map { ContactStatus(it.name, it.phone, SENDING, 1, now) }, body,
        )
        _entries.value = (listOf(e) + _entries.value).take(MAX)
        save()
        return e.id
    }

    /**
     * A contact that already failed stays failed even if a later SMS part reports success (the text is
     * incomplete), and a delivery report is not undone by a later part's "sent".
     */
    fun setContact(ctx: Context, id: String, phone: String, status: String) = update(ctx, id) { e ->
        e.copy(contacts = e.contacts.map {
            val keep = it.phone != phone ||
                (it.status.startsWith("Failed") && (status == SENT || status == DELIVERED)) ||
                (it.status == DELIVERED && status == SENT)
            if (keep) it else it.copy(status = status)
        })
    }

    /** A retry is starting for this contact: back to "Sending" and one more attempt counted. */
    fun markSending(ctx: Context, id: String, phone: String) = update(ctx, id) { e ->
        e.copy(contacts = e.contacts.map {
            if (it.phone != phone) it else it.copy(status = SENDING, attempts = it.attempts + 1, lastTryMs = System.currentTimeMillis())
        })
    }

    fun setHavens(ctx: Context, id: String, n: Int) = update(ctx, id) { it.copy(havens = n) }

    @Synchronized
    private fun update(ctx: Context, id: String, f: (Entry) -> Entry) {
        init(ctx)
        _entries.value = _entries.value.map { if (it.id == id) f(it) else it }
        save()
    }

    private fun save() {
        val arr = JSONArray()
        _entries.value.forEach { e ->
            val cs = JSONArray()
            e.contacts.forEach {
                cs.put(
                    JSONObject().put("name", it.name).put("phone", it.phone).put("status", it.status)
                        .put("attempts", it.attempts).put("lastTry", it.lastTryMs),
                )
            }
            arr.put(
                JSONObject().put("id", e.id).put("kind", e.kind).put("t", e.timeMs)
                    .put("lat", e.lat ?: JSONObject.NULL).put("lon", e.lon ?: JSONObject.NULL)
                    .put("havens", e.havens ?: JSONObject.NULL).put("contacts", cs)
                    .put("body", e.body ?: JSONObject.NULL),
            )
        }
        runCatching { file?.writeText(arr.toString()) }
    }

    private fun parse(s: String): List<Entry> {
        val arr = JSONArray(s)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val cs = o.getJSONArray("contacts")
            val t = o.getLong("t")
            Entry(
                o.getString("id"), o.getString("kind"), t,
                if (o.isNull("lat")) null else o.getDouble("lat"),
                if (o.isNull("lon")) null else o.getDouble("lon"),
                if (o.isNull("havens")) null else o.getInt("havens"),
                (0 until cs.length()).map { j ->
                    val c = cs.getJSONObject(j)
                    ContactStatus(c.getString("name"), c.getString("phone"), c.getString("status"), c.optInt("attempts", 1), c.optLong("lastTry", t))
                },
                if (o.isNull("body")) null else o.optString("body"),
            )
        }
    }
}
