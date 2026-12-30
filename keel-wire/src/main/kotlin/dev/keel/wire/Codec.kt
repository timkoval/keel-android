package dev.keel.wire

/** Postcard 1.0 reader/writer: LEB128 varints, zigzag i64, 1-byte enum discriminants. */
class PostcardWriter {
    private val out = ArrayList<Byte>()
    fun toByteArray(): ByteArray = out.toByteArray()

    fun u8(value: Int) { out.add((value and 0xff).toByte()) }
    fun bool(value: Boolean) = u8(if (value) 1 else 0)
    fun varint(value: ULong) {
        var v = value
        while (v >= 0x80uL) {
            out.add(((v and 0x7fuL) or 0x80uL).toByte())
            v = v shr 7
        }
        out.add(v.toByte())
    }
    fun u16(value: Int) = varint(value.toULong())
    fun u32(value: Long) = varint(value.toULong())
    fun u32(value: Int) = varint(value.toULong())
    fun u64(value: Long) = varint(value.toULong())
    fun bytes(value: ByteArray) {
        varint(value.size.toULong())
        value.forEach { out.add(it) }
    }
    fun i64(value: Long) {
        val zig = (value shl 1) xor (value shr 63)
        varint(zig.toULong())
    }
    fun string(value: String) {
        val bytes = value.encodeToByteArray()
        varint(bytes.size.toULong())
        bytes.forEach { out.add(it) }
    }
    fun optString(value: String?) {
        if (value == null) { u8(0) } else { u8(1); string(value) }
    }
    fun optU16(value: Int?) {
        if (value == null) { u8(0) } else { u8(1); u16(value) }
    }
    fun optU32(value: Long?) {
        if (value == null) { u8(0) } else { u8(1); u32(value) }
    }
    fun optI64(value: Long?) {
        if (value == null) { u8(0) } else { u8(1); i64(value) }
    }
    fun <T> list(values: List<T>, write: (T) -> Unit) {
        u32(values.size.toLong())
        values.forEach(write)
    }
}

class PostcardReader(private val bytes: ByteArray) {
    var pos = 0
        private set
    private fun need(n: Int) {
        if (pos + n > bytes.size) throw IllegalArgumentException("short postcard payload at $pos")
    }
    fun u8(): Int { need(1); return bytes[pos++].toInt() and 0xff }
    fun bool(): Boolean = when (u8()) { 0 -> false; 1 -> true; else -> throw IllegalArgumentException("bad bool") }
    fun varint(): ULong {
        var result = 0uL
        var shift = 0
        while (true) {
            if (shift > 63) throw IllegalArgumentException("varint too long")
            val b = u8()
            result = result or ((b and 0x7f).toULong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }
    fun u16(): Int {
        val v = varint()
        if (v > 0xffffuL) throw IllegalArgumentException("u16 overflow")
        return v.toInt()
    }
    fun u32(): Long {
        val v = varint()
        if (v > 0xffffffffuL) throw IllegalArgumentException("u32 overflow")
        return v.toLong()
    }
    fun u64(): Long = varint().toLong()
    fun bytes(): ByteArray {
        val len = u32()
        if (len > FRAME_MAX) throw IllegalArgumentException("byte array too long")
        val n = len.toInt()
        need(n)
        val out = bytes.copyOfRange(pos, pos + n)
        pos += n
        return out
    }
    fun i64(): Long {
        val zig = varint()
        return ((zig shr 1).toLong()) xor (-(zig and 1u).toLong())
    }
    fun string(): String {
        val len = u32()
        if (len > 8 * 1024 * 1024) throw IllegalArgumentException("string too long")
        val n = len.toInt()
        need(n)
        val text = bytes.copyOfRange(pos, pos + n).decodeToString()
        pos += n
        return text
    }
    fun optString(): String? = if (u8() == 1) string() else null
    fun optU16(): Int? = if (u8() == 1) u16() else null
    fun optU32(): Long? = if (u8() == 1) u32() else null
    fun optI64(): Long? = if (u8() == 1) i64() else null
    fun <T> list(read: () -> T): List<T> {
        val len = u32()
        if (len > 1_000_000) throw IllegalArgumentException("list too long")
        return List(len.toInt()) { read() }
    }
    fun done(): Boolean = pos == bytes.size
}
