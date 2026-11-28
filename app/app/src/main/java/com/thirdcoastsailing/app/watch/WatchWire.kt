package com.thirdcoastsailing.app.watch

import kotlin.math.floor

/*
 * Garmin watch link: the bytes on the wire. A straight port of the watch project's reference/wire.js
 * (Documents\Garmin Apps\TCSCompanion; PROTOCOL.md section 8). Both ends must produce exactly the bytes of the shared
 * test vectors (WatchWireTest here, reference/wire.test.js there). Change only together.
 *
 * Values: null, Boolean, Int (32-bit), String (<= 255 UTF-8 bytes) and List (<= 255 items). No floats: the sender
 * scales to fixed point. Decoded numbers come back as Int, lists as List<Any?>.
 */
object WatchWire {
    private const val T_NULL = 0; private const val T_FALSE = 1; private const val T_TRUE = 2
    private const val T_I8 = 3; private const val T_I16 = 4; private const val T_I32 = 5
    private const val T_STR = 6; private const val T_ARR = 7

    /** Each GATT write / notification is at most this many bytes (fits the default ATT MTU). */
    const val CHUNK = 20
    private const val FIRST = 0x80
    private const val LAST = 0x40

    /** Manufacturer-specific data company id in the beacon (0xFFFF: test / unregistered). */
    const val COMPANY = 0xFFFF
    /** Longest boat name in the beacon, in UTF-8 bytes. */
    const val NAME_MAX = 14
    private const val AD_VER = 1

    // ---------------------------------------------------------------- values

    /** Encode one value (usually the message array). Doubles are rounded like JavaScript's Math.round. */
    fun encode(v: Any?): ByteArray = Out().also { put(v, it) }.bytes()

    private fun put(v: Any?, out: Out) {
        when (v) {
            null -> out.add(T_NULL)
            false -> out.add(T_FALSE)
            true -> out.add(T_TRUE)
            is Int -> putInt(v, out)
            is Long -> putInt(v.toInt(), out)
            is Short -> putInt(v.toInt(), out)
            is Byte -> putInt(v.toInt(), out)
            is Double -> putInt(floor(v + 0.5).toInt(), out)
            is Float -> putInt(floor(v + 0.5).toInt(), out)
            is String -> {
                val b = v.toByteArray(Charsets.UTF_8)
                require(b.size <= 255) { "string too long" }
                out.add(T_STR); out.add(b.size); b.forEach { out.add(it.toInt()) }
            }
            is List<*> -> {
                require(v.size <= 255) { "array too long" }
                out.add(T_ARR); out.add(v.size)
                for (x in v) put(x, out)
            }
            is IntArray -> put(v.toList(), out)
            else -> throw IllegalArgumentException("unsupported value $v")
        }
    }

    private fun putInt(n: Int, out: Out) {
        when (n) {
            in -128..127 -> { out.add(T_I8); out.add(n) }
            in -32768..32767 -> { out.add(T_I16); out.add(n); out.add(n shr 8) }
            else -> { out.add(T_I32); out.add(n); out.add(n shr 8); out.add(n shr 16); out.add(n ushr 24) }
        }
    }

    /** Decode one value; throws on a bad tag, a short buffer or trailing bytes. */
    fun decode(bytes: ByteArray): Any? {
        var i = 0
        fun u8(): Int { if (i >= bytes.size) throw IllegalArgumentException("short"); return bytes[i++].toInt() and 0xFF }
        fun value(): Any? = when (val t = u8()) {
            T_NULL -> null
            T_FALSE -> false
            T_TRUE -> true
            T_I8 -> u8().toByte().toInt()
            T_I16 -> (u8() or (u8() shl 8)).toShort().toInt()
            T_I32 -> u8() or (u8() shl 8) or (u8() shl 16) or (u8() shl 24)
            T_STR -> {
                val n = u8()
                if (i + n > bytes.size) throw IllegalArgumentException("short")
                String(bytes, i, n, Charsets.UTF_8).also { i += n }
            }
            T_ARR -> { val n = u8(); List(n) { value() } }
            else -> throw IllegalArgumentException("bad tag $t at ${i - 1}")
        }
        val v = value()
        if (i != bytes.size) throw IllegalArgumentException("trailing bytes")
        return v
    }

    // ---------------------------------------------------------------- framing

    /**
     * Split one encoded message into chunks of at most [CHUNK] bytes. Byte 0 of each: bit 7 first chunk, bit 6 last
     * chunk, bits 0-5 the message counter (0-63, rolling, per direction).
     */
    fun frame(msg: ByteArray, counter: Int): List<ByteArray> {
        val pay = CHUNK - 1
        val n = maxOf(1, (msg.size + pay - 1) / pay)
        return List(n) { k ->
            val from = k * pay; val to = minOf(msg.size, from + pay)
            val h = (if (k == 0) FIRST else 0) or (if (k == n - 1) LAST else 0) or (counter and 0x3F)
            byteArrayOf(h.toByte()) + msg.copyOfRange(from, to)
        }
    }

    /** Collects chunks from one sender; [push] returns the decoded message when one completes. Bad sequences drop. */
    class Reassembler {
        private var buf: Out? = null
        private var id = -1

        fun push(chunk: ByteArray): Any? {
            if (chunk.isEmpty()) return null
            val h = chunk[0].toInt() and 0xFF
            val cid = h and 0x3F
            if (h and FIRST != 0) { buf = Out(); id = cid }
            else if (buf == null || cid != id) { buf = null; return null }
            val b = buf!!
            for (k in 1 until chunk.size) b.add(chunk[k].toInt())
            if (h and LAST != 0) {
                buf = null
                return runCatching { decode(b.bytes()) }.getOrNull()
            }
            return null
        }
    }

    // ---------------------------------------------------------------- advertising

    /** Beacon data: 'T' 'C' 0x01, boatId (uint32 LE), then the boat name in UTF-8, cut to 14 bytes at a whole character. */
    fun advert(boatId: Int, name: String?): ByteArray {
        var s = name ?: ""
        var nb = s.toByteArray(Charsets.UTF_8)
        while (nb.size > NAME_MAX) {
            s = s.substring(0, s.offsetByCodePoints(s.length, -1))
            nb = s.toByteArray(Charsets.UTF_8)
        }
        return byteArrayOf(0x54, 0x43, AD_VER.toByte(), boatId.toByte(), (boatId shr 8).toByte(),
            (boatId shr 16).toByte(), (boatId ushr 24).toByte()) + nb
    }

    /** The label a watch shows for a beacon: the name, or "TCS" + the last 4 hex digits of the boat id. */
    fun label(boatId: Int, name: String?): String =
        if (!name.isNullOrEmpty()) name else "TCS " + "%04X".format(boatId and 0xFFFF)

    /** Parse beacon data; null if it isn't a TCS beacon. (Used by the tests; the watch does this for real.) */
    fun parseAdvert(b: ByteArray?): Pair<Int, String>? {
        if (b == null || b.size < 7 || b[0] != 0x54.toByte() || b[1] != 0x43.toByte() || b[2] != AD_VER.toByte()) return null
        val id = (b[3].toInt() and 0xFF) or ((b[4].toInt() and 0xFF) shl 8) or ((b[5].toInt() and 0xFF) shl 16) or
            ((b[6].toInt() and 0xFF) shl 24)
        val name = String(b, 7, b.size - 7, Charsets.UTF_8)
        return id to label(id, name)
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** Growable byte buffer. */
    private class Out {
        private var a = ByteArray(64)
        private var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(a.size * 2)
            a[n++] = v.toByte()
        }
        fun bytes(): ByteArray = a.copyOf(n)
    }
}
