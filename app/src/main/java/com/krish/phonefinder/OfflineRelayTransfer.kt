package com.krish.phonefinder

/**
 * Frames one validated OfflineRelayPacket for legacy BLE ATT payloads.
 *
 * Wire format: magic(2), transferId(2), fragmentIndex(1), fragmentCount(1),
 * followed by at most 14 data bytes. A 40-byte relay packet uses 3 frames.
 */
internal object OfflineRelayTransfer {
    const val FRAME_SIZE = 20
    private const val HEADER_SIZE = 6
    private const val CHUNK_SIZE = FRAME_SIZE - HEADER_SIZE
    private const val MAGIC_1: Byte = 0x50
    private const val MAGIC_2: Byte = 0x46
    private const val MAX_FRAGMENTS = 8
    private const val MAX_ASSEMBLIES = 16
    private const val ASSEMBLY_TTL_MS = 30_000L

    data class Fragment(
        val transferId: Int,
        val index: Int,
        val count: Int,
        val payload: ByteArray
    )

    private data class Assembly(
        val count: Int,
        val parts: Array<ByteArray?>,
        var updatedAt: Long
    )

    private val assemblies = LinkedHashMap<Int, Assembly>()

    fun fragment(packet: ByteArray, transferId: Int): List<ByteArray> {
        require(packet.size == OfflineRelayPacketCodec.PACKET_SIZE) { "Unexpected relay packet size" }
        require(transferId in 0..0xffff) { "Invalid transfer id" }
        val count = (packet.size + CHUNK_SIZE - 1) / CHUNK_SIZE
        require(count in 1..MAX_FRAGMENTS)
        return (0 until count).map { index ->
            val start = index * CHUNK_SIZE
            val end = minOf(start + CHUNK_SIZE, packet.size)
            ByteArray(HEADER_SIZE + end - start).also { frame ->
                frame[0] = MAGIC_1
                frame[1] = MAGIC_2
                frame[2] = (transferId ushr 8).toByte()
                frame[3] = transferId.toByte()
                frame[4] = index.toByte()
                frame[5] = count.toByte()
                packet.copyInto(frame, HEADER_SIZE, start, end)
            }
        }
    }

    /**
     * Returns a complete packet only after every fragment has arrived.
     * Repeated fragments are harmless; malformed frames are rejected.
     */
    @Synchronized
    fun accept(frame: ByteArray, now: Long = System.currentTimeMillis()): ByteArray? {
        expire(now)
        if (frame.size !in (HEADER_SIZE + 1)..FRAME_SIZE ||
            frame[0] != MAGIC_1 || frame[1] != MAGIC_2
        ) return null

        val transferId = ((frame[2].toInt() and 0xff) shl 8) or (frame[3].toInt() and 0xff)
        val index = frame[4].toInt() and 0xff
        val count = frame[5].toInt() and 0xff
        if (count !in 1..MAX_FRAGMENTS || index !in 0 until count) return null

        var assembly = assemblies[transferId]
        if (assembly == null || assembly.count != count) {
            if (assemblies.size >= MAX_ASSEMBLIES) {
                val oldest = assemblies.minByOrNull { it.value.updatedAt }?.key
                if (oldest != null) assemblies.remove(oldest)
            }
            assembly = Assembly(count, arrayOfNulls(count), now)
            assemblies[transferId] = assembly
        }
        assembly.updatedAt = now
        val payload = frame.copyOfRange(HEADER_SIZE, frame.size)
        val previous = assembly.parts[index]
        if (previous != null && !previous.contentEquals(payload)) {
            assemblies.remove(transferId)
            return null
        }
        assembly.parts[index] = payload
        if (assembly.parts.any { it == null }) return null

        val complete = assembly.parts.filterNotNull().fold(ByteArray(0)) { acc, part -> acc + part }
        assemblies.remove(transferId)
        if (complete.size != OfflineRelayPacketCodec.PACKET_SIZE) return null
        return complete
    }

    @Synchronized
    fun clear() = assemblies.clear()

    @Synchronized
    private fun expire(now: Long) {
        val iterator = assemblies.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value.updatedAt > ASSEMBLY_TTL_MS) iterator.remove()
        }
    }
}
