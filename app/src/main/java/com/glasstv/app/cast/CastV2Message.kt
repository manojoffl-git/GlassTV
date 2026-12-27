package com.glasstv.app.cast

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Minimal protobuf codec for CASTV2 CastMessage:
 *
 * message CastMessage {
 *   required ProtocolVersion protocol_version = 1; // CASTV2_1_0 = 0
 *   required string source_id = 2;
 *   required string destination_id = 3;
 *   required string namespace = 4;
 *   required PayloadType payload_type = 5;         // STRING = 0, BINARY = 1
 *   optional string payload_utf8 = 6;
 *   optional bytes payload_binary = 7;
 * }
 */
data class CastV2Message(
    val sourceId: String,
    val destinationId: String,
    val namespace: String,
    val payloadUtf8: String? = null,
    val payloadBinary: ByteArray? = null,
    val protocolVersion: Int = PROTOCOL_VERSION_CASTV2_1_0,
) {
    val isBinary: Boolean get() = payloadBinary != null

    fun toBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarintField(out, 1, protocolVersion.toLong())
        writeStringField(out, 2, sourceId)
        writeStringField(out, 3, destinationId)
        writeStringField(out, 4, namespace)
        if (payloadBinary != null) {
            writeVarintField(out, 5, PAYLOAD_TYPE_BINARY.toLong())
            writeBytesField(out, 7, payloadBinary)
        } else {
            writeVarintField(out, 5, PAYLOAD_TYPE_STRING.toLong())
            writeStringField(out, 6, payloadUtf8 ?: "")
        }
        return out.toByteArray()
    }

    fun writeFramedTo(output: OutputStream) {
        val body = toBytes()
        val len = body.size
        val header = byteArrayOf(
            ((len ushr 24) and 0xFF).toByte(),
            ((len ushr 16) and 0xFF).toByte(),
            ((len ushr 8) and 0xFF).toByte(),
            (len and 0xFF).toByte(),
        )
        output.write(header)
        output.write(body)
        output.flush()
    }

    companion object {
        const val PROTOCOL_VERSION_CASTV2_1_0 = 0
        const val PAYLOAD_TYPE_STRING = 0
        const val PAYLOAD_TYPE_BINARY = 1

        private const val WIRE_VARINT = 0
        private const val WIRE_64BIT = 1
        private const val WIRE_LENGTH_DELIMITED = 2
        private const val WIRE_32BIT = 5

        fun readFramedFrom(input: InputStream): CastV2Message {
            val header = readFully(input, 4)
            val length = ((header[0].toInt() and 0xFF) shl 24) or
                ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            if (length <= 0 || length > 1024 * 1024) {
                throw IllegalStateException("Invalid CASTV2 frame length: $length")
            }
            val payload = readFully(input, length)
            return parseFrom(payload)
        }

        fun parseFrom(data: ByteArray): CastV2Message {
            var pos = 0
            var protocolVersion = 0
            var sourceId = ""
            var destinationId = ""
            var namespace = ""
            var payloadType = PAYLOAD_TYPE_STRING
            var payloadUtf8: String? = null
            var payloadBinary: ByteArray? = null

            while (pos < data.size) {
                val (tag, nextPos) = readVarint(data, pos)
                pos = nextPos
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x07).toInt()

                when (wireType) {
                    WIRE_VARINT -> {
                        val (value, p) = readVarint(data, pos)
                        pos = p
                        when (fieldNumber) {
                            1 -> protocolVersion = value.toInt()
                            5 -> payloadType = value.toInt()
                        }
                    }

                    WIRE_LENGTH_DELIMITED -> {
                        val (lenLong, p) = readVarint(data, pos)
                        val len = lenLong.toInt()
                        if (len < 0 || p + len > data.size) {
                            throw IllegalStateException("Truncated protobuf field $fieldNumber")
                        }
                        val bytes = data.copyOfRange(p, p + len)
                        pos = p + len
                        when (fieldNumber) {
                            2 -> sourceId = String(bytes, StandardCharsets.UTF_8)
                            3 -> destinationId = String(bytes, StandardCharsets.UTF_8)
                            4 -> namespace = String(bytes, StandardCharsets.UTF_8)
                            6 -> payloadUtf8 = String(bytes, StandardCharsets.UTF_8)
                            7 -> payloadBinary = bytes
                        }
                    }

                    WIRE_64BIT -> pos += 8
                    WIRE_32BIT -> pos += 4
                    else -> throw IllegalStateException("Unsupported protobuf wire type: $wireType")
                }
            }

            return CastV2Message(
                sourceId = sourceId,
                destinationId = destinationId,
                namespace = namespace,
                payloadUtf8 = if (payloadType == PAYLOAD_TYPE_STRING) payloadUtf8 else null,
                payloadBinary = if (payloadType == PAYLOAD_TYPE_BINARY) payloadBinary else null,
                protocolVersion = protocolVersion,
            )
        }

        private fun readFully(input: InputStream, count: Int): ByteArray {
            val buf = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(buf, offset, count - offset)
                if (read == -1) throw EOFException("Connection closed while reading CASTV2 frame")
                offset += read
            }
            return buf
        }

        private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
            var pos = start
            var result = 0L
            var shift = 0
            while (shift < 64) {
                if (pos >= data.size) throw IllegalStateException("Truncated protobuf varint")
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result to pos
                shift += 7
            }
            throw IllegalStateException("Malformed protobuf varint")
        }

        private fun writeVarintField(out: ByteArrayOutputStream, fieldNumber: Int, value: Long) {
            writeVarint(out, ((fieldNumber shl 3) or WIRE_VARINT).toLong())
            writeVarint(out, value)
        }

        private fun writeStringField(out: ByteArrayOutputStream, fieldNumber: Int, value: String) {
            val bytes = value.toByteArray(StandardCharsets.UTF_8)
            writeBytesField(out, fieldNumber, bytes)
        }

        private fun writeBytesField(out: ByteArrayOutputStream, fieldNumber: Int, bytes: ByteArray) {
            writeVarint(out, ((fieldNumber shl 3) or WIRE_LENGTH_DELIMITED).toLong())
            writeVarint(out, bytes.size.toLong())
            out.write(bytes)
        }

        private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
            var v = value
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    out.write(v.toInt())
                    return
                }
                out.write(((v.toInt() and 0x7F) or 0x80))
                v = v ushr 7
            }
        }
    }
}
