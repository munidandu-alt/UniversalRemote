package dev.muni.tclremote

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Tiny hand-written protobuf encoder/decoder. The Android TV remote protocol only
 * needs varints and length-delimited fields, so a full protobuf library isn't worth it.
 */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    private fun rawVarint(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    fun int(field: Int, value: Long): ProtoWriter {
        rawVarint((field shl 3).toLong())
        rawVarint(value)
        return this
    }

    fun int(field: Int, value: Int): ProtoWriter = int(field, value.toLong())

    fun bool(field: Int, value: Boolean): ProtoWriter = int(field, if (value) 1L else 0L)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        rawVarint(((field shl 3) or 2).toLong())
        rawVarint(value.size.toLong())
        out.write(value)
        return this
    }

    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, value: ProtoWriter): ProtoWriter = bytes(field, value.toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

class ProtoMessage(bytes: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()

    init {
        var pos = 0
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= bytes.size) throw EOFException("Truncated message")
                val b = bytes[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
                if (shift > 63) throw IOException("Bad varint")
            }
        }
        while (pos < bytes.size) {
            val tag = readVarint()
            val field = (tag ushr 3).toInt()
            val value: Any = when ((tag and 7).toInt()) {
                0 -> readVarint()
                1 -> { pos += 8; 0L }
                2 -> {
                    val len = readVarint().toInt()
                    if (len < 0 || pos + len > bytes.size) throw IOException("Bad length")
                    val v = bytes.copyOfRange(pos, pos + len)
                    pos += len
                    v
                }
                5 -> { pos += 4; 0L }
                else -> throw IOException("Unsupported wire type")
            }
            fields.getOrPut(field) { mutableListOf() }.add(value)
        }
    }

    fun has(field: Int): Boolean = fields.containsKey(field)

    fun long(field: Int): Long = fields[field]?.firstOrNull() as? Long ?: 0L

    fun int(field: Int): Int = long(field).toInt()

    fun bool(field: Int): Boolean = long(field) != 0L

    fun bytes(field: Int): ByteArray? = fields[field]?.firstOrNull() as? ByteArray

    fun message(field: Int): ProtoMessage? = bytes(field)?.let { ProtoMessage(it) }
}

/** Every message on the wire is prefixed with its length as a varint. */
object Framing {
    private const val MAX_FRAME = 1 shl 20

    fun frame(payload: ByteArray): ByteArray {
        val header = ByteArrayOutputStream()
        var v = payload.size.toLong()
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                header.write(v.toInt()); break
            }
            header.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        header.write(payload)
        return header.toByteArray()
    }

    fun write(out: OutputStream, payload: ByteArray) {
        out.write(frame(payload))
        out.flush()
    }

    /** Returns null if the stream ended cleanly before a new frame started. */
    fun read(input: InputStream): ByteArray? {
        var len = 0
        var shift = 0
        var first = true
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (first) return null
                throw EOFException("Connection closed mid-message")
            }
            first = false
            len = len or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
            if (shift > 28) throw IOException("Bad frame length")
        }
        if (len < 0 || len > MAX_FRAME) throw IOException("Frame too large")
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) throw EOFException("Connection closed mid-message")
            off += n
        }
        return buf
    }
}
