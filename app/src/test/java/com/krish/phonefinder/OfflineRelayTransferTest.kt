package com.krish.phonefinder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class OfflineRelayTransferTest {
    private fun packetBytes(): ByteArray = OfflineRelayPacketCodec.encode(
        OfflineRelayPacket(
            beaconToken = "00112233445566778899aabb",
            latitude = 28.6139,
            longitude = 77.2090,
            accuracyMeters = 12.5f,
            rssi = -62,
            seenAt = 1_800_000_000_000L,
            hopCount = 2
        )
    )

    @Test
    fun fragmentsStayWithinLegacyAttPayloadAndReassembleOutOfOrder() {
        val expected = packetBytes()
        val frames = OfflineRelayTransfer.fragment(expected, 0x1234)
        assert(frames.all { it.size <= OfflineRelayTransfer.FRAME_SIZE })
        assertNull(OfflineRelayTransfer.accept(frames[2], 100L))
        assertNull(OfflineRelayTransfer.accept(frames[0], 101L))
        val result = OfflineRelayTransfer.accept(frames[1], 102L)
        assertNotNull(result)
        assertArrayEquals(expected, result)
    }

    @Test
    fun duplicateFragmentDoesNotCorruptAssembly() {
        val expected = packetBytes()
        val frames = OfflineRelayTransfer.fragment(expected, 7)
        assertNull(OfflineRelayTransfer.accept(frames[0], 100L))
        assertNull(OfflineRelayTransfer.accept(frames[0], 101L))
        assertNull(OfflineRelayTransfer.accept(frames[1], 102L))
        assertArrayEquals(expected, OfflineRelayTransfer.accept(frames[2], 103L))
    }

    @Test
    fun expiredPartialTransferIsDiscarded() {
        val frames = OfflineRelayTransfer.fragment(packetBytes(), 8)
        assertNull(OfflineRelayTransfer.accept(frames[0], 100L))
        assertNull(OfflineRelayTransfer.accept(frames[1], 40_101L))
        assertNull(OfflineRelayTransfer.accept(frames[2], 40_102L))
    }

    @Test
    fun malformedHeaderIsRejected() {
        val frame = OfflineRelayTransfer.fragment(packetBytes(), 9).first().copyOf()
        frame[0] = 0
        assertNull(OfflineRelayTransfer.accept(frame, 100L))
    }
}
