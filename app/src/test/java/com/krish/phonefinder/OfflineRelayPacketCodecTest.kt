package com.krish.phonefinder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineRelayPacketCodecTest {
    private val sample = OfflineRelayPacket(
        beaconToken = "00112233445566778899aabb",
        latitude = 28.613939,
        longitude = 77.209023,
        accuracyMeters = 12.5f,
        rssi = -63,
        seenAt = 1_797_000_000_000L,
        hopCount = 2
    )

    @Test
    fun packetRoundTripsForOfflineTransfer() {
        val decoded = OfflineRelayPacketCodec.decode(OfflineRelayPacketCodec.encode(sample))
        assertNotNull(decoded)
        assertEquals(sample.beaconToken, decoded!!.beaconToken)
        assertEquals(sample.latitude, decoded.latitude, 0.000001)
        assertEquals(sample.longitude, decoded.longitude, 0.000001)
        assertEquals(sample.accuracyMeters, decoded.accuracyMeters, 0.001f)
        assertEquals(sample.rssi, decoded.rssi)
        assertEquals(sample.seenAt, decoded.seenAt)
        assertEquals(sample.hopCount, decoded.hopCount)
    }

    @Test
    fun corruptedPacketIsRejected() {
        val encoded = OfflineRelayPacketCodec.encode(sample)
        encoded[8] = (encoded[8].toInt() xor 0x20).toByte()
        assertNull(OfflineRelayPacketCodec.decode(encoded))
    }

    @Test
    fun packetWithTooManyHopsIsRejected() {
        val invalid = sample.copy(hopCount = OfflineRelayPacketCodec.MAX_HOPS + 1)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            OfflineRelayPacketCodec.encode(invalid)
        }
    }

    @Test
    fun packetWithInvalidCoordinatesIsRejected() {
        val invalid = sample.copy(latitude = 91.0)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            OfflineRelayPacketCodec.encode(invalid)
        }
    }
}
