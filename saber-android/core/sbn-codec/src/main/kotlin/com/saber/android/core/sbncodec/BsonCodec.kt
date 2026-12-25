package com.saber.android.core.sbncodec

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Lightweight, zero-dependency BSON 1.1 reader/writer supporting all types used by Saber `.sbn2`
 * (Double, UTF-8 String, Embedded Document, Array, Binary, Boolean, Int32, Int64, Null).
 */
object BsonCodec {
    private const val TYPE_DOUBLE: Byte = 0x01
    private const val TYPE_STRING: Byte = 0x02
    private const val TYPE_DOCUMENT: Byte = 0x03
    private const val TYPE_ARRAY: Byte = 0x04
    private const val TYPE_BINARY: Byte = 0x05
    private const val TYPE_BOOLEAN: Byte = 0x08
    private const val TYPE_DATETIME: Byte = 0x09
    private const val TYPE_NULL: Byte = 0x0A
    private const val TYPE_INT32: Byte = 0x10
    private const val TYPE_TIMESTAMP: Byte = 0x11
    private const val TYPE_INT64: Byte = 0x12

    data class BsonBinary(val subtype: Byte = 0x00, val data: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is BsonBinary && subtype == other.subtype && data.contentEquals(other.data)

        override fun hashCode(): Int = 31 * subtype.hashCode() + data.contentHashCode()
    }

    fun decodeDocument(bytes: ByteArray): Map<String, Any?> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return readDocument(buf)
    }

    fun encodeDocument(doc: Map<String, Any?>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((key, value) in doc) {
            writeElement(body, key, value)
        }
        body.write(0x00) // document terminator
        val bodyBytes = body.toByteArray()
        val totalSize = 4 + bodyBytes.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(totalSize)
        out.put(bodyBytes)
        return out.array()
    }

    private fun readDocument(buf: ByteBuffer): Map<String, Any?> {
        val startPos = buf.position()
        val docSize = buf.int
        val endPos = startPos + docSize
        val map = LinkedHashMap<String, Any?>()
        while (buf.position() < endPos - 1) {
            val type = buf.get()
            if (type == 0x00.toByte()) break
            val key = readCString(buf)
            map[key] = readValue(buf, type)
        }
        buf.position(endPos)
        return map
    }

    private fun readArray(buf: ByteBuffer): List<Any?> {
        val doc = readDocument(buf)
        return doc.entries
            .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
            .map { it.value }
    }

    private fun readValue(buf: ByteBuffer, type: Byte): Any? = when (type) {
        TYPE_DOUBLE -> buf.double
        TYPE_STRING -> {
            val len = buf.int
            val bytes = ByteArray((len - 1).coerceAtLeast(0))
            buf.get(bytes)
            if (len > 0) buf.get() // trailing NUL
            String(bytes, StandardCharsets.UTF_8)
        }
        TYPE_DOCUMENT -> readDocument(buf)
        TYPE_ARRAY -> readArray(buf)
        TYPE_BINARY -> {
            val len = buf.int
            val subtype = buf.get()
            val data = ByteArray(len)
            buf.get(data)
            BsonBinary(subtype, data)
        }
        TYPE_BOOLEAN -> buf.get() != 0x00.toByte()
        TYPE_DATETIME, TYPE_TIMESTAMP, TYPE_INT64 -> buf.long
        TYPE_NULL -> null
        TYPE_INT32 -> buf.int
        else -> throw IllegalArgumentException("Unsupported BSON element type: 0x${type.toUByte().toString(16)}")
    }

    private fun readCString(buf: ByteBuffer): String {
        val out = ByteArrayOutputStream()
        while (buf.hasRemaining()) {
            val b = buf.get()
            if (b == 0x00.toByte()) break
            out.write(b.toInt())
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun writeElement(out: ByteArrayOutputStream, key: String, value: Any?) {
        when (value) {
            null -> {
                out.write(TYPE_NULL.toInt())
                writeCString(out, key)
            }
            is Double -> {
                out.write(TYPE_DOUBLE.toInt())
                writeCString(out, key)
                writeDouble(out, value)
            }
            is Float -> {
                out.write(TYPE_DOUBLE.toInt())
                writeCString(out, key)
                writeDouble(out, value.toDouble())
            }
            is String -> {
                out.write(TYPE_STRING.toInt())
                writeCString(out, key)
                val utf8 = value.toByteArray(StandardCharsets.UTF_8)
                writeInt32(out, utf8.size + 1)
                out.write(utf8)
                out.write(0x00)
            }
            is Boolean -> {
                out.write(TYPE_BOOLEAN.toInt())
                writeCString(out, key)
                out.write(if (value) 0x01 else 0x00)
            }
            is Int -> {
                out.write(TYPE_INT32.toInt())
                writeCString(out, key)
                writeInt32(out, value)
            }
            is Long -> {
                out.write(TYPE_INT64.toInt())
                writeCString(out, key)
                writeInt64(out, value)
            }
            is BsonBinary -> {
                out.write(TYPE_BINARY.toInt())
                writeCString(out, key)
                writeInt32(out, value.data.size)
                out.write(value.subtype.toInt())
                out.write(value.data)
            }
            is ByteArray -> {
                out.write(TYPE_BINARY.toInt())
                writeCString(out, key)
                writeInt32(out, value.size)
                out.write(0x00)
                out.write(value)
            }
            is Map<*, *> -> {
                out.write(TYPE_DOCUMENT.toInt())
                writeCString(out, key)
                @Suppress("UNCHECKED_CAST")
                out.write(encodeDocument(value as Map<String, Any?>))
            }
            is List<*> -> {
                out.write(TYPE_ARRAY.toInt())
                writeCString(out, key)
                val indexed = LinkedHashMap<String, Any?>(value.size)
                value.forEachIndexed { idx, item -> indexed[idx.toString()] = item }
                out.write(encodeDocument(indexed))
            }
            else -> throw IllegalArgumentException("Unsupported BSON value type: ${value::class.java}")
        }
    }

    private fun writeCString(out: ByteArrayOutputStream, str: String) {
        out.write(str.toByteArray(StandardCharsets.UTF_8))
        out.write(0x00)
    }

    private fun writeInt32(out: ByteArrayOutputStream, value: Int) {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value)
        out.write(buf.array())
    }

    private fun writeInt64(out: ByteArrayOutputStream, value: Long) {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value)
        out.write(buf.array())
    }

    private fun writeDouble(out: ByteArrayOutputStream, value: Double) {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(value)
        out.write(buf.array())
    }
}
