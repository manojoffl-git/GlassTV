package com.glasstv.app.cast

import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Packetizes encoded H.264 access units into Cast Streaming RTP packets:
 *  - 12-byte standard RTP header (marker bit set on last packet of frame)
 *  - 7-byte Cast-specific header:
 *      byte 12: flags (0x80 = keyframe, 0x40 = ref frame id present? Note: always present)
 *      byte 13: frame_id & 0xFF
 *      bytes 14-15: packet_id (uint16 BE)
 *      bytes 16-17: max_packet_id (uint16 BE)
 *      byte 18: referenced_frame_id & 0xFF
 *  - AES-128-CTR encrypted payload:
 *      IV = 16 bytes zero, bytes 8..11 = frame_id (uint32 BE), XORed with aesIvMask.
 *
 * Also retains recent frames in a small ring buffer for RTCP NACK retransmission.
 */
class CastRtpPacketizer(
    private val ssrc: Int,
    private val payloadType: Int,
    private val aesKey: ByteArray,
    private val aesIvMask: ByteArray,
    private val maxPayloadSize: Int = 1200, // safe under Wi-Fi hotspot MTU with headroom
    private val maxCachedFrames: Int = 45,
) {
    private val secretKey = SecretKeySpec(aesKey, "AES")
    private val cipher: Cipher = Cipher.getInstance("AES/CTR/NoPadding")

    private var sequenceNumber = 0
    private var lastKeyFrameId = 0

    // Retransmission cache: frameId -> list of complete UDP packets
    private val frameCache = object : LinkedHashMap<Int, List<ByteArray>>(maxCachedFrames + 8, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, List<ByteArray>>?): Boolean {
            return size > maxCachedFrames // ~1.5s window
        }
    }

    @Synchronized
    fun packetizeFrame(
        frameId: Int,
        isKeyFrame: Boolean,
        rtpTimestamp90kHz: Long,
        accessUnit: ByteArray,
    ): List<ByteArray> {
        val encrypted = encryptFrame(frameId, accessUnit)
        val referencedFrameId = if (isKeyFrame) {
            lastKeyFrameId = frameId
            frameId
        } else {
            (frameId - 1).coerceAtLeast(lastKeyFrameId)
        }

        val packetCount = ((encrypted.size + maxPayloadSize - 1) / maxPayloadSize).coerceAtLeast(1)
        val maxPacketId = (packetCount - 1).coerceAtMost(0xFFFF)
        val packets = ArrayList<ByteArray>(packetCount)

        for (packetId in 0 until packetCount) {
            val start = packetId * maxPayloadSize
            val end = (start + maxPayloadSize).coerceAtMost(encrypted.size)
            val chunkLen = end - start
            val isLast = packetId == maxPacketId

            val pkt = ByteArray(RTP_HEADER_SIZE + CAST_HEADER_SIZE + chunkLen)
            val buf = ByteBuffer.wrap(pkt)

            // Standard 12-byte RTP header
            buf.put(0x80.toByte()) // V=2, P=0, X=0, CC=0
            buf.put(((if (isLast) 0x80 else 0x00) or (payloadType and 0x7F)).toByte())
            buf.putShort((sequenceNumber and 0xFFFF).toShort())
            sequenceNumber = (sequenceNumber + 1) and 0xFFFF
            buf.putInt(rtpTimestamp90kHz.toInt())
            buf.putInt(ssrc)

            // 7-byte Cast header
            // 0x80 = Keyframe (K), 0x40 = Reference frame ID present (R, always set)
            val castFlags = (if (isKeyFrame) 0x80 else 0x00) or 0x40
            buf.put(castFlags.toByte())
            buf.put((frameId and 0xFF).toByte())
            buf.putShort((packetId and 0xFFFF).toShort())
            buf.putShort((maxPacketId and 0xFFFF).toShort())
            buf.put((referencedFrameId and 0xFF).toByte())

            // Encrypted payload chunk
            buf.put(encrypted, start, chunkLen)
            packets.add(pkt)
        }

        frameCache[frameId] = packets
        return packets
    }

    @Synchronized
    fun getPacketsForRetransmit(truncatedFrameId: Int, packetIds: List<Int>, currentFrameId: Int): List<ByteArray> {
        val fullFrameId = reconstructFrameId(truncatedFrameId, currentFrameId)
        val cached = frameCache[fullFrameId] ?: return emptyList()
        if (packetIds.isEmpty()) return cached // empty list means resend entire frame
        return packetIds.mapNotNull { pid -> cached.getOrNull(pid) }
    }

    @Synchronized
    fun clearCache() {
        frameCache.clear()
    }

    private fun encryptFrame(frameId: Int, plain: ByteArray): ByteArray {
        val iv = ByteArray(16)
        // Big-endian 32-bit frameId in bytes 8..11
        iv[8] = ((frameId ushr 24) and 0xFF).toByte()
        iv[9] = ((frameId ushr 16) and 0xFF).toByte()
        iv[10] = ((frameId ushr 8) and 0xFF).toByte()
        iv[11] = (frameId and 0xFF).toByte()
        for (i in 0 until 16) {
            iv[i] = (iv[i].toInt() xor aesIvMask[i].toInt()).toByte()
        }
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    companion object {
        const val RTP_HEADER_SIZE = 12
        const val CAST_HEADER_SIZE = 7

        fun reconstructFrameId(truncated8: Int, latestFrameId: Int): Int {
            val low = truncated8 and 0xFF
            var candidate = (latestFrameId and 0xFF.inv()) or low
            if (candidate > latestFrameId + 64) {
                candidate -= 256
            } else if (candidate < latestFrameId - 192) {
                candidate += 256
            }
            return candidate
        }
    }
}
