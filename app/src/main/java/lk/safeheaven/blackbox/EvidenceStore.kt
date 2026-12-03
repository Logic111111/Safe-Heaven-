package lk.safeheaven.blackbox

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import lk.safeheaven.core.ChainItem
import lk.safeheaven.core.EvidenceChain
import lk.safeheaven.core.Fix
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import lk.safeheaven.trip.TripBus
import org.json.JSONObject
import java.io.File

/**
 * Offline evidence queue in app-private storage, one hash chain per case. Item seq 0 is the chain
 * root h0 = SHA-256(bytes); every later item links to the one before it. Items are flushed strictly
 * in sequence to the `evidence` Edge Function, which recomputes the chain and returns a receipt
 * that is stored next to the item together with the device id.
 *
 * [caseId] is a trip alert id, or with [vault] = true a standalone Black Box / Taxi Photo case that
 * the server creates on first upload without paging anyone.
 */
class EvidenceStore(
    private val context: Context,
    val caseId: String,
    private val vault: Boolean = false,
    label: String? = null,
) {
    private val dir = File(context.filesDir, "evidence/$caseId").apply { mkdirs() }
    private val lock = Mutex()
    private val prefs = Prefs.get(context)
    private val labelFile = File(dir, ".label")

    init {
        if (vault) File(dir, ".vault").createNewFile()
        if (label != null && !labelFile.exists()) labelFile.writeText(label)
    }

    /** What captured this case ("Black Box recording", "Taxi photo", …), shown in My Vault. */
    val label: String
        get() = runCatching { labelFile.readText() }.getOrNull() ?: if (vault) "Evidence" else "Trip alarm"

    fun items(): List<JSONObject> = metas().map { JSONObject(it.readText()) }

    fun sizeOf(item: JSONObject): Long = File(dir, item.getString("file")).length()

    fun createdMs(): Long = metas().firstOrNull()?.let { JSONObject(it.readText()).optLong("ts") } ?: dir.lastModified()

    /**
     * Testing tool: flips the first byte of the newest item so the tamper check catches it; calling it
     * again flips it back. Returns true when the item is now altered, null when there is nothing to alter.
     */
    fun tamperToggle(): Boolean? {
        val o = items().lastOrNull() ?: return null
        val f = File(dir, o.getString("file"))
        val bytes = runCatching { f.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        bytes[0] = (bytes[0].toInt() xor 0xFF).toByte()
        f.writeBytes(bytes)
        val marker = File(dir, ".tampered")
        if (marker.exists()) marker.delete() else marker.createNewFile()
        return marker.exists()
    }

    /** Re-hashes every stored item. Null = untouched since capture, else the seq of the first changed item. */
    suspend fun verify(): Int? = withContext(Dispatchers.IO) {
        EvidenceChain.firstBroken(
            items().map { o ->
                ChainItem(
                    o.getInt("seq"),
                    runCatching { File(dir, o.getString("file")).readBytes() }.getOrDefault(ByteArray(0)),
                    o.getLong("ts"), o.getDouble("lat"), o.getDouble("lon"), o.getString("sha256"),
                    if (o.isNull("prev")) null else o.getString("prev"),
                )
            },
            caseId,
        )
    }

    private fun meta(seq: Int) = File(dir, "%06d.json".format(seq))
    private fun metas() = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }

    /**
     * Appends one item to the chain; returns its seq. [kind] is "photo" (JPEG), "audio" (AAC) or
     * "file" (anything picked from the phone, kept with its own [mime] type and [ext]).
     */
    suspend fun add(
        kind: String, bytes: ByteArray, tsMs: Long, lat: Double, lon: Double,
        mime: String? = null, ext: String? = null,
    ): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            val last = metas().lastOrNull()?.let { JSONObject(it.readText()) }
            val seq = (last?.getInt("seq") ?: -1) + 1
            val prev = last?.getString("sha256")
            val hash = EvidenceChain.hex(
                if (prev == null) EvidenceChain.h0(bytes)
                else EvidenceChain.next(EvidenceChain.fromHex(prev), bytes, seq, tsMs, lat, lon, caseId),
            )
            val suffix = when (kind) {
                "photo" -> "jpg"
                "audio" -> "m4a"
                else -> ext?.lowercase()?.filter { it.isLetterOrDigit() }?.take(5)?.ifEmpty { null } ?: "bin"
            }
            val data = File(dir, "%06d.%s".format(seq, suffix))
            data.writeBytes(bytes)
            meta(seq).writeText(
                JSONObject()
                    .put("seq", seq).put("kind", kind).put("file", data.name)
                    .put("mime", mime ?: JSONObject.NULL)
                    .put("ts", tsMs).put("lat", lat).put("lon", lon)
                    .put("sha256", hash).put("prev", prev ?: JSONObject.NULL)
                    .put("device_id", prefs.deviceId)
                    .put("uploaded", false)
                    .toString(),
            )
            seq
        }
    }

    /** Saved / uploaded item counts, for the feature status lines. */
    fun counts(): Pair<Int, Int> {
        val all = metas().map { JSONObject(it.readText()) }
        return all.size to all.count { it.optBoolean("uploaded") }
    }

    /** Uploads pending items in order; stops at the first failure so the chain stays gap-free. */
    suspend fun flush(api: SupabaseApi): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!api.configured || !api.isOnline()) return@withContext 0
            runCatching { api.ensureRegistered() }.onFailure {
                TripBus.log("evidence queued, registration failed: ${it.message}")
                return@withContext 0
            }
            var sent = 0
            for (m in metas()) {
                val o = JSONObject(m.readText())
                if (o.optBoolean("uploaded")) continue
                val headers = buildMap {
                    put("X-Alert-Id", caseId)
                    put("X-Seq", o.getInt("seq").toString())
                    put("X-Kind", o.getString("kind"))
                    put("X-Sha256", o.getString("sha256"))
                    if (!o.isNull("prev")) put("X-Prev-Hash", o.getString("prev"))
                    put("X-Client-Ts", o.getLong("ts").toString())
                    put("X-Lat", o.getDouble("lat").toString())
                    put("X-Lon", o.getDouble("lon").toString())
                    put("X-Device-Id", o.getString("device_id"))
                    if (vault) put("X-Vault", "1")
                    // The server picks the stored type from this extension (allowlist), not from the phone.
                    if (o.getString("kind") == "file") put("X-File-Ext", o.getString("file").substringAfterLast('.'))
                }
                val receipt = runCatching {
                    api.uploadEvidence(headers, File(dir, o.getString("file")).readBytes())
                }.getOrElse {
                    TripBus.log("evidence seq ${o.getInt("seq")} queued: ${it.message}")
                    return@withContext sent
                }
                o.put("uploaded", true).put("receipt", receipt)
                m.writeText(o.toString())
                sent++
                TripBus.log("evidence seq ${o.getInt("seq")} stored, server ${receipt.optString("server_received_at")}")
            }
            sent
        }
    }

    /** Records 5 s audio chunks into this chain and uploads each one as it closes. */
    fun recordAudio(scope: CoroutineScope, api: SupabaseApi, fix: () -> Fix?, onChange: () -> Unit = {}): AudioChunker =
        AudioChunker(context, File(context.filesDir, "evidence_raw/$caseId")) { file, startedAt ->
            val f = fix()
            // Blocking on the recorder thread keeps chunks in recording order.
            runBlocking { add("audio", file.readBytes(), startedAt, f?.lat ?: 0.0, f?.lon ?: 0.0) }
            file.delete()
            onChange()
            scope.launch(Dispatchers.IO) { flush(api); onChange() }
        }.also { it.start() }

    companion object {
        /** Every case on this phone, newest first. */
        fun cases(context: Context): List<EvidenceStore> =
            File(context.filesDir, "evidence").listFiles().orEmpty().filter { it.isDirectory }
                .map { EvidenceStore(context, it.name, File(it, ".vault").exists()) }
                .filter { it.counts().first > 0 }
                .sortedByDescending { it.createdMs() }

        /** Retries every case that still has items waiting (recorded or captured while offline). */
        suspend fun flushPending(context: Context) {
            val api = SupabaseApi.get(context)
            File(context.filesDir, "evidence").listFiles().orEmpty().filter { it.isDirectory }.forEach { d ->
                // A case being recorded right now may be read mid-write; the server dedupes repeats.
                runCatching {
                    val store = EvidenceStore(context, d.name, File(d, ".vault").exists())
                    val (saved, uploaded) = store.counts()
                    if (uploaded < saved) store.flush(api)
                }
            }
        }
    }
}
