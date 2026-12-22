package com.krish.phonefinder

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Compact, versioned payload exchanged between opted-in phones over a BLE GATT
 * characteristic. The payload contains an observation, not a live GPS feed.
 */
internal data class OfflineRelayPacket(
    val beaconToken: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val rssi: Int,
    val seenAt: Long,
    val hopCount: Int
)

internal object OfflineRelayPacketCodec {
    private const val VERSION: Byte = 1
    private const val TOKEN_BYTES = 12
    private const val BODY_SIZE = 1 + TOKEN_BYTES + 4 + 4 + 4 + 1 + 8 + 1
    const val PACKET_SIZE = BODY_SIZE + 4
    const val MAX_HOPS = 8

    fun encode(packet: OfflineRelayPacket): ByteArray {
        validate(packet)
        val body = ByteBuffer.allocate(BODY_SIZE).order(ByteOrder.BIG_ENDIAN)
        body.put(VERSION)
        for (index in 0 until TOKEN_BYTES) {
            val byteIndex = index * 2
            body.put(packet.beaconToken.substring(byteIndex, byteIndex + 2).toInt(16).toByte())
        }
        body.putInt((packet.latitude * 1_000_000).toInt())
        body.putInt((packet.longitude * 1_000_000).toInt())
        body.putFloat(packet.accuracyMeters)
        body.put(packet.rssi.toByte())
        body.putLong(packet.seenAt)
        body.put(packet.hopCount.toByte())

        val bytes = body.array()
        val crc = CRC32().apply { update(bytes) }.value
        return ByteBuffer.allocate(PACKET_SIZE).order(ByteOrder.BIG_ENDIAN)
            .put(bytes)
            .putInt(crc.toInt())
            .array()
    }

    fun decode(bytes: ByteArray): OfflineRelayPacket? {
        if (bytes.size != PACKET_SIZE) return null
        val body = bytes.copyOfRange(0, BODY_SIZE)
        val expectedCrc = ByteBuffer.wrap(bytes, BODY_SIZE, 4).order(ByteOrder.BIG_ENDIAN).int
        val actualCrc = CRC32().apply { update(body) }.value.toInt()
        if (expectedCrc != actualCrc) return null

        return runCatching {
            val input = ByteBuffer.wrap(body).order(ByteOrder.BIG_ENDIAN)
            require(input.get() == VERSION) { "Unsupported relay packet version" }
            val token = ByteArray(TOKEN_BYTES).also(input::get).joinToString("") {
                "%02x".format(it.toInt() and 0xff)
            }
            val packet = OfflineRelayPacket(
                beaconToken = token,
                latitude = input.int / 1_000_000.0,
                longitude = input.int / 1_000_000.0,
                accuracyMeters = input.float,
                rssi = input.get().toInt(),
                seenAt = input.long,
                hopCount = input.get().toInt() and 0xff
            )
            validate(packet)
            packet
        }.getOrNull()
    }

    private fun validate(packet: OfflineRelayPacket) {
        require(packet.beaconToken.length == TOKEN_BYTES * 2 &&
            packet.beaconToken.all { it in "0123456789abcdefABCDEF" })
        require(packet.latitude.isFinite() && packet.latitude in -90.0..90.0)
        require(packet.longitude.isFinite() && packet.longitude in -180.0..180.0)
        require(packet.accuracyMeters.isFinite() && packet.accuracyMeters in 0f..10_000f)
        require(packet.rssi in -127..0)
        require(packet.seenAt > 0L)
        require(packet.hopCount in 0..MAX_HOPS)
    }
}
