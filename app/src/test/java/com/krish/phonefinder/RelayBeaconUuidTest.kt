package com.krish.phonefinder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.UUID

class RelayBeaconUuidTest {

    @Test
    fun tokenRoundTripsThroughServiceUuid() {
        val token = ByteArray(12) { index -> (index * 17 + 3).toByte() }

        val encoded = RelayBeaconUuid.fromToken(token)
        val decoded = RelayBeaconUuid.tokenFrom(encoded)

        assertArrayEquals(token, decoded)
    }

    @Test
    fun ordinaryPhoneFinderServiceUuidIsNotRelayBeacon() {
        val ordinaryUuid = UUID.fromString("7a1f0001-8b2c-4d3e-9f10-123456789abc")

        assertNull(RelayBeaconUuid.tokenFrom(ordinaryUuid))
    }

    @Test
    fun tokenMustBeExactlyTwelveBytes() {
        assertThrows(IllegalArgumentException::class.java) {
            RelayBeaconUuid.fromToken(ByteArray(11))
        }
    }
}
