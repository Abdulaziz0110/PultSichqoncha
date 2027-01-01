package uz.pult.engine.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Writes the few protobuf field types the Android TV remote protocol needs. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun number(field: Int, value: Int): ProtoWriter {
        varint(out, (field.toLong() shl 3))
        varint(out, value.toLong())
        return this
    }

    fun text(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        varint(out, (field.toLong() shl 3) or 2)
        varint(out, value.size.toLong())
        out.write(value)
        return this
    }

    fun message(field: Int, build: ProtoWriter.() -> Unit): ProtoWriter = bytes(field, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()

    internal companion object {
        fun varint(out: OutputStream, value: Long) {
            var rest = value
            while (rest and 0x7FL.inv() != 0L) {
                out.write(((rest and 0x7F) or 0x80).toInt())
                rest = rest ushr 7
            }
            out.write(rest.toInt())
        }
    }
}

/** A parsed protobuf message; the last value of a field wins, unknown fields are simply there. */
class ProtoMessage private constructor(private val numbers: Map<Int, Long>, private val blobs: Map<Int, ByteArray>) {
    fun has(field: Int): Boolean = field in numbers || field in blobs

    fun number(field: Int): Int = numbers[field]?.toInt() ?: 0

    fun text(field: Int): String = blobs[field]?.toString(Charsets.UTF_8) ?: ""

    fun bytes(field: Int): ByteArray = blobs[field] ?: ByteArray(0)

    /** The nested message, an empty one when the field is missing. */
    fun message(field: Int): ProtoMessage = parse(bytes(field))

    companion object {
        /** Throws [IOException] for broken data. */
        fun parse(data: ByteArray): ProtoMessage {
            val numbers = HashMap<Int, Long>()
            val blobs = HashMap<Int, ByteArray>()
            var at = 0
            fun varint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    if (at >= data.size || shift > 63) throw IOException("Broken number")
                    val b = data[at++].toInt()
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                }
            }
            while (at < data.size) {
                val tag = varint()
                val field = (tag ushr 3).toInt()
                when ((tag and 7).toInt()) {
                    0 -> numbers[field] = varint()
                    1 -> at += 8
                    2 -> {
                        val size = varint()
                        if (size < 0 || size > data.size - at) throw IOException("Broken length")
                        blobs[field] = data.copyOfRange(at, at + size.toInt())
                        at += size.toInt()
                    }
                    5 -> at += 4
                    else -> throw IOException("Unknown wire type")
                }
            }
            if (at > data.size) throw IOException("Broken message")
            return ProtoMessage(numbers, blobs)
        }
    }
}

/** Messages on the wire: length as a varint, then the message. */
internal object ProtoStream {
    private const val MAX_MESSAGE = 1 shl 20

    fun write(output: OutputStream, message: ByteArray) {
        val frame = ByteArrayOutputStream(message.size + 5)
        ProtoWriter.varint(frame, message.size.toLong())
        frame.write(message)
        output.write(frame.toByteArray())
        output.flush()
    }

    /** Returns null when the other side closed the stream between two messages. */
    fun read(input: InputStream): ByteArray? {
        var size = 0L
        var shift = 0
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (shift == 0) return null
                throw EOFException()
            }
            size = size or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) throw IOException("Broken length")
        }
        if (size > MAX_MESSAGE) throw IOException("Message too large")
        val data = ByteArray(size.toInt())
        var at = 0
        while (at < data.size) {
            val n = input.read(data, at, data.size - at)
            if (n < 0) throw EOFException()
            at += n
        }
        return data
    }
}
