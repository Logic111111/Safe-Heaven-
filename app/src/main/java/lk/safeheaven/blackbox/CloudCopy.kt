package lk.safeheaven.blackbox

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import lk.safeheaven.core.EvidenceChain
import lk.safeheaven.data.Contact
import lk.safeheaven.data.Prefs
import lk.safeheaven.net.SupabaseApi
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cloud copy: downloads what the cloud holds and saves it to Downloads/SafeHeaven. Separate from My Vault on
 * purpose: it never touches the vault's files or its upload queue. Each file is checked against the hash chain
 * recorded at upload, and only matching files are saved. With a recovery code (new phone) it also brings back
 * her circle.
 */
object CloudCopy {
    class CaseCopy(val caseId: String, val label: String, val startedMs: Long, val saved: Int, val total: Int)
    class Result(val cases: List<CaseCopy>, val saved: Int, val mismatched: Int, val contacts: Int)

    suspend fun download(context: Context, code: String? = null): Result = withContext(Dispatchers.IO) {
        val api = SupabaseApi.get(context)
        api.ensureRegistered()
        val res = api.restore(code?.trim())
        val out = mutableListOf<CaseCopy>()
        var saved = 0; var mismatched = 0
        val cases = res.optJSONArray("cases") ?: JSONArray()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val caseId = c.getString("case_id")
            val items = c.getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.sortedBy { it.getInt("seq") }
            var ok = 0
            for (o in items) {
                val bytes = o.optString("url").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { runCatching { api.download(it) }.getOrNull() }
                if (bytes == null || !matches(bytes, o, caseId)) { mismatched++; continue }
                val ext = o.optString("ext", "bin")
                save(context, "SafeHeaven/${caseId.take(8)}", "%03d.%s".format(o.getInt("seq") + 1, ext), ext, bytes)
                ok++
            }
            saved += ok
            out += CaseCopy(caseId, label(c, items), items.firstOrNull()?.optLong("ts") ?: 0L, ok, items.size)
        }
        Result(out, saved, mismatched, res.optJSONObject("profile")?.let { restoreCircle(context, api, it) } ?: 0)
    }

    /** Same chain rule the server enforced at upload: h0 = SHA-256(bytes), later items link to the one before. */
    private fun matches(bytes: ByteArray, o: JSONObject, caseId: String): Boolean {
        val seq = o.getInt("seq")
        val h = if (seq == 0 || o.isNull("prev")) EvidenceChain.h0(bytes)
        else EvidenceChain.next(EvidenceChain.fromHex(o.getString("prev")), bytes, seq, o.getLong("ts"), o.getDouble("lat"), o.getDouble("lon"), caseId)
        return EvidenceChain.hex(h) == o.getString("sha256")
    }

    /** The labels My Vault uses for the same kinds of case. */
    private fun label(c: JSONObject, items: List<JSONObject>): String = when {
        c.optString("status") == "vault" -> when (items.firstOrNull()?.optString("kind")) {
            "audio" -> "Black Box recording"; "photo" -> "Taxi photo"; else -> "Added from phone"
        }
        c.optBoolean("trip") -> "Trip alarm"
        else -> "SOS recording"
    }

    /** Public Downloads through MediaStore: no storage permission needed on Android 10+. */
    private fun save(context: Context, folder: String, name: String, ext: String, bytes: ByteArray) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$folder")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("could not create $name")
        resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("could not write $name")
    }

    /** Adds the old phone's contacts she does not have yet, then syncs the circle to this account. */
    private suspend fun restoreCircle(context: Context, api: SupabaseApi, profile: JSONObject): Int {
        val prefs = Prefs.get(context)
        if (prefs.name.isBlank()) prefs.name = profile.optString("name")
        if (prefs.phone.isBlank()) prefs.phone = profile.optString("phone")
        val digits = { s: String -> s.filter(Char::isDigit).takeLast(9) }
        val have = prefs.contacts.map { digits(it.phone) }.toSet()
        val cloud = profile.optJSONArray("contacts") ?: JSONArray()
        val added = (0 until cloud.length()).map { cloud.getJSONObject(it) }
            .map { Contact(it.optString("name"), it.optString("phone")) }
            .filter { it.phone.isNotBlank() && digits(it.phone) !in have }
            .distinctBy { digits(it.phone) }
        if (added.isNotEmpty()) {
            prefs.contacts = prefs.contacts + added
            runCatching { api.register() }
        }
        return added.size
    }
}
