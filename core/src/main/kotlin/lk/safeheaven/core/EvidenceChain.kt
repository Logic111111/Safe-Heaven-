package lk.safeheaven.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * BlackBox hash chain:
 *   h0 = SHA256(plate_photo_bytes)
 *   hn = SHA256(h(n-1) || chunk_n || n || t_n || GPS_n || alertId)
 *
 * Canonical encodings (mirrored byte-for-byte by supabase/functions/_shared/chain.ts):
 *   n        u32 big-endian
 *   t_n      i64 big-endian, epoch milliseconds
 *   GPS_n    lat i32 BE (deg * 1e7) || lon i32 BE (deg * 1e7)
 *   alertId  16 raw UUID bytes
 */
/** One stored evidence item as [EvidenceChain.firstBroken] re-checks it. */
class ChainItem(
    val seq: Int, val bytes: ByteArray, val tsMs: Long, val lat: Double, val lon: Double,
    val sha256: String, val prev: String?,
) {
    fun copy(bytes: ByteArray = this.bytes, prev: String? = this.prev) = ChainItem(seq, bytes, tsMs, lat, lon, sha256, prev)
}

object EvidenceChain {
    fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        parts.forEach(md::update)
        return md.digest()
    }

    fun h0(photoBytes: ByteArray): ByteArray = sha256(photoBytes)

    fun next(
        prev: ByteArray,
        chunk: ByteArray,
        n: Int,
        timeMs: Long,
        lat: Double,
        lon: Double,
        alertId: String,
    ): ByteArray {
        val meta = ByteBuffer.allocate(4 + 8 + 4 + 4)
        meta.putInt(n)
        meta.putLong(timeMs)
        meta.putInt(Math.round(lat * 1e7).toInt())
        meta.putInt(Math.round(lon * 1e7).toInt())
        return sha256(prev, chunk, meta.array(), uuidBytes(alertId))
    }

    fun uuidBytes(id: String): ByteArray {
        val u = UUID.fromString(id)
        return ByteBuffer.allocate(16).putLong(u.mostSignificantBits).putLong(u.leastSignificantBits).array()
    }

    /** Recomputes the chain from the stored bytes. Null when intact, else the seq of the first bad item. */
    fun firstBroken(items: List<ChainItem>, caseId: String): Int? {
        var prev: String? = null
        items.forEachIndexed { i, it ->
            val expected = if (i == 0) h0(it.bytes)
            else next(fromHex(prev!!), it.bytes, it.seq, it.tsMs, it.lat, it.lon, caseId)
            if (it.seq != i || it.prev != prev || hex(expected) != it.sha256) return it.seq
            prev = it.sha256
        }
        return null
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    fun fromHex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
