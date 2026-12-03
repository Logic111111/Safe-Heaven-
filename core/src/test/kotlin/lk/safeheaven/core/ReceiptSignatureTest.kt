package lk.safeheaven.core

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiptSignatureTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val msg = ReceiptSignature.message("123e4567-e89b-12d3-a456-426614174000", 3, "ab".repeat(32), "2026-11-29T10:00:00.000Z")

    /** What WebCrypto (the Edge Function) produces: raw r||s, 32 bytes each. */
    private fun p1363(message: String): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").apply { initSign(keys.private); update(message.toByteArray()) }.sign()
        // DER: 30 len 02 lr r 02 ls s
        var i = 2
        fun int(): ByteArray {
            check(der[i] == 0x02.toByte()); val len = der[i + 1].toInt(); val v = der.copyOfRange(i + 2, i + 2 + len); i += 2 + len
            return BigInteger(1, v).toByteArray().let { b -> ByteArray(32).also { b.copyInto(it, 32 - minOf(32, b.size), maxOf(0, b.size - 32)) } }
        }
        return int() + int()
    }

    @Test fun `message joins the receipt fields`() {
        assertEquals("123e4567-e89b-12d3-a456-426614174000|3|${"ab".repeat(32)}|2026-11-29T10:00:00.000Z", msg)
    }

    @Test fun `server style signature verifies`() {
        assertTrue(ReceiptSignature.verify(keys.public.encoded, msg, p1363(msg)))
    }

    @Test fun `changed receipt does not verify`() {
        assertFalse(ReceiptSignature.verify(keys.public.encoded, msg.replace("|3|", "|4|"), p1363(msg)))
    }

    @Test fun `malformed signature returns false`() {
        assertFalse(ReceiptSignature.verify(keys.public.encoded, msg, ByteArray(63)))
    }
}
