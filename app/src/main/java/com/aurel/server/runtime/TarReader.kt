package com.aurel.server.runtime

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

class TarEntry(
    val name: String,
    val size: Long,
    /** '0' file, '5' directory, '2' symlink, '1' hard link. */
    val type: Char,
    val mode: Int,
    val linkName: String,
)

/** Minimal streaming tar reader: ustar, GNU long names and pax path/linkpath/size. */
class TarReader(private val input: InputStream) {
    private val block = ByteArray(512)

    /** Calls [action] for each entry; the stream passed in is valid only during the call. */
    fun forEach(action: (TarEntry, InputStream) -> Unit) {
        var longName: String? = null
        var longLink: String? = null
        var pax = HashMap<String, String>()
        while (true) {
            if (!readBlock()) return
            if (block.all { it == 0.toByte() }) return
            val type = (block[156].toInt().takeIf { it != 0 } ?: '0'.code).toChar()
            var size = parseSize(block, 124, 12)
            when (type) {
                'L', 'K', 'x' -> {
                    val data = readFully(size)
                    skipPadding(size)
                    when (type) {
                        'L' -> longName = cString(data)
                        'K' -> longLink = cString(data)
                        else -> pax = parsePax(data)
                    }
                    continue
                }
                'g' -> { skipFully(size + padding(size)); continue }
            }
            pax["size"]?.toLongOrNull()?.let { size = it }
            var name = longName ?: pax["path"] ?: run {
                val n = str(block, 0, 100)
                val prefix = str(block, 345, 155)
                if (prefix.isNotEmpty()) "$prefix/$n" else n
            }
            val link = longLink ?: pax["linkpath"] ?: str(block, 157, 100)
            val mode = parseSize(block, 100, 8).toInt()
            longName = null; longLink = null; pax = HashMap()
            val entry = TarEntry(name, size, type, mode, link)
            val limited = Limited(input, size)
            action(entry, limited)
            limited.drain()
            skipFully(padding(size))
        }
    }

    private fun padding(size: Long) = (512 - size % 512) % 512

    private fun skipPadding(size: Long) = skipFully(padding(size))

    private fun readBlock(): Boolean {
        var off = 0
        while (off < 512) {
            val n = input.read(block, off, 512 - off)
            if (n < 0) {
                if (off == 0) return false
                throw EOFException("Truncated tar header")
            }
            off += n
        }
        return true
    }

    private fun readFully(size: Long): ByteArray {
        require(size in 0..(1 shl 20)) { "Unreasonable tar metadata size" }
        val out = ByteArray(size.toInt())
        var off = 0
        while (off < out.size) {
            val n = input.read(out, off, out.size - off)
            if (n < 0) throw EOFException("Truncated tar metadata")
            off += n
        }
        return out
    }

    private fun skipFully(count: Long) {
        var left = count
        val buf = ByteArray(8192)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw EOFException("Truncated tar data")
            left -= n
        }
    }

    private fun str(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun cString(b: ByteArray): String = str(b, 0, b.size)

    private fun parseSize(b: ByteArray, off: Int, len: Int): Long {
        if (b[off].toInt() and 0x80 != 0) { // base-256
            var v = (b[off].toInt() and 0x7f).toLong()
            for (i in 1 until len) v = (v shl 8) or (b[off + i].toLong() and 0xff)
            return v
        }
        val s = str(b, off, len).trim()
        return if (s.isEmpty()) 0 else s.toLong(8)
    }

    private fun parsePax(data: ByteArray): HashMap<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (i < data.size) {
            var sp = i
            while (sp < data.size && data[sp] != ' '.code.toByte()) sp++
            val len = String(data, i, sp - i, Charsets.US_ASCII).toIntOrNull() ?: break
            if (len <= 0 || i + len > data.size) break
            val rec = String(data, sp + 1, i + len - sp - 2, Charsets.UTF_8)
            val eq = rec.indexOf('=')
            if (eq > 0) out[rec.substring(0, eq)] = rec.substring(eq + 1)
            i += len
        }
        return out
    }

    private class Limited(private val src: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val v = src.read()
            if (v < 0) throw EOFException("Truncated tar entry")
            left--
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw EOFException("Truncated tar entry")
            left -= n
            return n
        }

        fun drain() {
            val buf = ByteArray(8192)
            while (left > 0) {
                val n = src.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw EOFException("Truncated tar entry")
                left -= n
            }
        }
    }
}

/** Reads the members of an `ar` archive (a .deb file); returns the named member's bytes stream. */
object ArReader {
    fun forEach(input: InputStream, action: (name: String, size: Long, data: InputStream) -> Unit) {
        val magic = ByteArray(8)
        readFully(input, magic)
        if (String(magic, Charsets.US_ASCII) != "!<arch>\n") throw IOException("Not an ar archive")
        val hdr = ByteArray(60)
        while (true) {
            val first = input.read()
            if (first < 0) return
            hdr[0] = first.toByte()
            readFully(input, hdr, 1, 59)
            val name = String(hdr, 0, 16, Charsets.US_ASCII).trim().trimEnd('/')
            val size = String(hdr, 48, 10, Charsets.US_ASCII).trim().toLong()
            val bounded = object : InputStream() {
                var left = size
                override fun read(): Int = if (left <= 0) -1 else input.read().also { if (it >= 0) left-- }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (left <= 0) return -1
                    val n = input.read(b, off, minOf(len.toLong(), left).toInt())
                    if (n > 0) left -= n
                    return n
                }
            }
            action(name, size, bounded)
            var rest = bounded.left + (size % 2)
            val buf = ByteArray(8192)
            while (rest > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), rest).toInt())
                if (n < 0) throw EOFException("Truncated ar archive")
                rest -= n
            }
        }
    }

    private fun readFully(input: InputStream, b: ByteArray, off: Int = 0, len: Int = b.size) {
        var o = off
        while (o < off + len) {
            val n = input.read(b, o, off + len - o)
            if (n < 0) throw EOFException("Truncated ar archive")
            o += n
        }
    }
}
