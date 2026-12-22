package com.krish.phonefinder

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Encodes the 96-bit opaque relay token into a private 128-bit service UUID.
 * The fixed 32-bit namespace distinguishes relay beacons from ordinary
 * Phone Finder GATT advertisements without using Manufacturer Specific Data.
 */
internal object RelayBeaconUuid {
    private const val NAMESPACE_PREFIX = 0x50464E52 // "PFNR"
    private const val TOKEN_LENGTH_BYTES = 12

    fun fromToken(tokenBytes: ByteArray): UUID {
        require(tokenBytes.size == TOKEN_LENGTH_BYTES) {
            "Relay token must be exactly 12 bytes"
        }
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(NAMESPACE_PREFIX)
        buffer.put(tokenBytes)
        buffer.flip()
        return UUID(buffer.long, buffer.long)
    }

    fun tokenFrom(uuid: UUID): ByteArray? {
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buffer.putLong(uuid.mostSignificantBits)
        buffer.putLong(uuid.leastSignificantBits)
        buffer.flip()

        if (buffer.int != NAMESPACE_PREFIX) return null

        return ByteArray(TOKEN_LENGTH_BYTES).also(buffer::get)
    }
}
