package lk.safeheaven.mesh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import lk.safeheaven.trip.TripBus

/**
 * Receipts for her own Bluetooth SOS: a phone nearby relayed a packet, the server took it and handed back a receipt
 * only her key could make, and that phone broadcast it. Only receipts for packets of the current SOS count, so an old
 * one replayed later cannot fake "delivered".
 */
object MeshAcks {
    @Volatile private var firstCounter = Int.MAX_VALUE
    private val _heardAt = MutableStateFlow(0L)
    /** When the last valid receipt for this SOS arrived (epoch ms), 0 before any. */
    val heardAt: StateFlow<Long> = _heardAt

    /** A new SOS broadcast is starting: nothing counts until its first packet is known ([expectFrom]). */
    fun reset() {
        firstCounter = Int.MAX_VALUE
        _heardAt.value = 0L
    }

    /** The first packet counter of this SOS broadcast; receipts for earlier packets never count. */
    fun expectFrom(counter: Int) {
        firstCounter = counter
    }

    fun heard(counter: Int) {
        if (counter < firstCounter) return
        if (_heardAt.value == 0L) TripBus.log("receipt: SOS reached Safe Heaven through a phone nearby")
        _heardAt.value = System.currentTimeMillis()
    }
}
