package lk.safeheaven.core

import java.util.Base64

/**
 * Carries the same signed 27-byte SOS packets as the Bluetooth mesh inside one ordinary SMS, for when the
 * phone has mobile signal but no internet: "Safe Heaven SOS relay SH1:<base64>:<base64>". Base64 stays in
 * the plain GSM alphabet, so two packets fit in a single 160-character text. The server checks each packet's
 * HMAC exactly as for a Bluetooth relay, so a forged or altered text is rejected there.
 */
object SmsRelayCode {
    const val TAG = "SH1:"

    fun encode(packets: List<ByteArray>): String =
        "Safe Heaven SOS relay $TAG" + packets.joinToString(":") { Base64.getEncoder().encodeToString(it) }

    /** The packets in a received text; empty for any other text, or one that is cut or garbled. */
    fun decode(text: String): List<ByteArray> {
        val start = text.indexOf(TAG)
        if (start < 0) return emptyList()
        return text.substring(start + TAG.length).trim().split(':').mapNotNull { part ->
            runCatching { Base64.getDecoder().decode(part.trim()) }.getOrNull()?.takeIf { MeshPacket.looksLikeMeshPacket(it) }
        }
    }
}
