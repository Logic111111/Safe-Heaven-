package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmsRelayCodeTest {
    private val keys = MeshPacket.Keys(ByteArray(16) { it.toByte() }, ByteArray(16) { (it + 16).toByte() })
    private val loc = MeshPacket.encode(keys, 123456L, 7, MeshPacket.INITIAL_TTL, MeshPacket.Body.Location(6.9276, 79.8451, 12, 6, 80, MeshPacket.FLAG_PANIC))
    private val plate = MeshPacket.encode(keys, 123456L, 8, MeshPacket.INITIAL_TTL, MeshPacket.Body.Plate("WP CAB-1234"))

    @Test
    fun `two packets fit in one plain text and come back intact`() {
        val text = SmsRelayCode.encode(listOf(loc, plate))
        assertTrue(text.length <= 160, "single SMS: ${text.length} chars")
        assertTrue(text.all { it.code < 128 }, "plain GSM characters only")
        val back = SmsRelayCode.decode(text)
        assertEquals(2, back.size)
        assertContentEquals(loc, back[0])
        assertContentEquals(plate, back[1])
    }

    @Test
    fun `ordinary texts and garbage are ignored`() {
        assertTrue(SmsRelayCode.decode("Hi, are you coming home?").isEmpty())
        assertTrue(SmsRelayCode.decode("Safe Heaven SOS relay SH1:not-base64!!").isEmpty())
        assertTrue(SmsRelayCode.decode("SH1:" + java.util.Base64.getEncoder().encodeToString(ByteArray(10))).isEmpty(), "wrong size")
    }

    @Test
    fun `a carrier prefix before the code does not matter`() {
        val back = SmsRelayCode.decode("FWD: " + SmsRelayCode.encode(listOf(loc)))
        assertContentEquals(loc, back.single())
    }
}
