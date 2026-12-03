package lk.safeheaven.core

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Server-signed evidence receipts: the `evidence` Edge Function signs [message] with an ECDSA P-256
 * key (WebCrypto, raw r||s "P1363" format); the phone checks it against the pinned public key (SPKI).
 */
object ReceiptSignature {
    fun message(alertId: String, seq: Int, sha256: String, serverTs: String): String = "$alertId|$seq|$sha256|$serverTs"

    fun verify(spki: ByteArray, message: String, p1363: ByteArray): Boolean = runCatching {
        if (p1363.size != 64) return false
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(message.toByteArray())
            verify(p1363ToDer(p1363))
        }
    }.getOrDefault(false)

    /** Java's ECDSA wants ASN.1 DER: SEQUENCE { INTEGER r, INTEGER s }. */
    fun p1363ToDer(sig: ByteArray): ByteArray {
        fun int(part: ByteArray): ByteArray {
            var v = part.dropWhile { it == 0.toByte() }.toByteArray()
            if (v.isEmpty()) v = byteArrayOf(0)
            if (v[0] < 0) v = byteArrayOf(0) + v // keep it positive
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val body = int(sig.copyOfRange(0, 32)) + int(sig.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}
