package com.kalley.remote

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/** Mini escritor de Protocol Buffers (lo justo para hablar con la TV). */
class PbWriter {
    private val o = ByteArrayOutputStream()
    private fun v(x: Long) {
        var n = x
        while ((n and -128L) != 0L) {
            o.write(((n and 0x7FL) or 0x80L).toInt())
            n = n ushr 7
        }
        o.write(n.toInt())
    }
    fun varint(f: Int, x: Long) = apply { v((f shl 3).toLong()); v(x) }
    fun bytes(f: Int, b: ByteArray) = apply { v(((f shl 3) or 2).toLong()); v(b.size.toLong()); o.write(b) }
    fun str(f: Int, s: String) = bytes(f, s.toByteArray())
    fun msg(f: Int, build: PbWriter.() -> Unit) = bytes(f, PbWriter().apply(build).toBytes())
    fun toBytes(): ByteArray = o.toByteArray()
}

/** Mini lector: guarda enteros y bloques por número de campo. */
class PbReader(private val d: ByteArray) {
    val ints = HashMap<Int, Long>()
    val blobs = HashMap<Int, ByteArray>()
    private var p = 0
    private fun v(): Long {
        var r = 0L
        var s = 0
        while (true) {
            val b = d[p++].toInt()
            r = r or ((b and 0x7F).toLong() shl s)
            if ((b and 0x80) == 0) break
            s += 7
        }
        return r
    }
    init {
        try {
            while (p < d.size) {
                val t = v().toInt()
                val f = t ushr 3
                when (t and 7) {
                    0 -> ints[f] = v()
                    2 -> { val l = v().toInt(); blobs[f] = d.copyOfRange(p, p + l); p += l }
                    1 -> p += 8
                    5 -> p += 4
                    else -> break
                }
            }
        } catch (_: Exception) {
        }
    }
}

object Frames {
    fun write(o: OutputStream, data: ByteArray) {
        val b = ByteArrayOutputStream()
        var n = data.size
        while (n >= 0x80) { b.write((n and 0x7F) or 0x80); n = n ushr 7 }
        b.write(n)
        b.write(data)
        o.write(b.toByteArray())
        o.flush()
    }

    fun read(i: InputStream): ByteArray {
        var len = 0
        var shift = 0
        while (true) {
            val b = i.read()
            if (b < 0) throw EOFException()
            len = len or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = i.read(buf, off, len - off)
            if (r < 0) throw EOFException()
            off += r
        }
        return buf
    }
}
