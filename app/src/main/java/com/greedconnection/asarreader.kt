package com.greedconnection

import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale

data class asarentry(
    val offset: Long,
    val size: Long
)

class asarreader(file: File) : Closeable {
    private val channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)
    private val entries = HashMap<String, asarentry>(4096)
    private val lowermap = HashMap<String, String>(4096)
    private var baseoffset = 0L
    private val filesize = channel.size()

    init {
        try {
            parseheader()
        } catch (t: Throwable) {
            runCatching { channel.close() }
            throw t
        }
    }

    private fun readfully(pos: Long, dest: ByteArray) {
        val buf = ByteBuffer.wrap(dest)
        var cur = pos
        while (buf.hasRemaining()) {
            val n = channel.read(buf, cur)
            if (n < 0) throw IllegalStateException("Unexpected EOF")
            cur += n.toLong()
        }
    }

    private fun parseheader() {
        if (filesize < 16L) {
            throw IllegalStateException("Invalid ASAR size")
        }
        val head = ByteArray(16)
        readfully(0L, head)
        val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        buf.int
        val headersize = buf.int.toLong() and 0xFFFFFFFFL
        buf.int
        val strlen = buf.int
        if (strlen <= 0 || strlen > 16 * 1024 * 1024) {
            throw IllegalStateException("Invalid ASAR header length")
        }
        if (16L + strlen.toLong() > filesize || headersize < 8L + strlen.toLong()) {
            throw IllegalStateException("Invalid ASAR header bounds")
        }
        baseoffset = 8L + headersize
        if (baseoffset > filesize) {
            throw IllegalStateException("Invalid ASAR base offset")
        }
        val jsonbytes = ByteArray(strlen)
        readfully(16L, jsonbytes)
        val root = JSONObject(String(jsonbytes, Charsets.UTF_8))
        walk(root, "", 0)
    }

    private fun walk(node: JSONObject, prefix: String, depth: Int) {
        if (depth > 64) return
        val files = node.optJSONObject("files") ?: return
        val keys = files.keys()
        val maxdata = filesize - baseoffset
        while (keys.hasNext()) {
            val name = keys.next()
            val child = files.optJSONObject(name) ?: continue
            val full = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.has("files")) {
                walk(child, full, depth + 1)
            } else if (child.has("offset") && !child.optBoolean("unpacked", false)) {
                val offset = child.optString("offset").toLongOrNull() ?: continue
                val size = child.optLong("size", -1L)
                if (offset < 0L || size < 0L || offset > maxdata || size > maxdata - offset) continue
                entries[full] = asarentry(offset, size)
                val lower = full.lowercase(Locale.ROOT)
                if (lower != full) lowermap[lower] = full
            }
        }
    }

    fun normalize(raw: String): String {
        val noquery = raw.substringBefore('?').substringBefore('#')
        val decoded = if (noquery.indexOf('%') >= 0) {
            val safe = noquery.replace("+", "%2B").replace(badpctregex, "%25")
            runCatching { URLDecoder.decode(safe, "UTF-8") }.getOrDefault(noquery)
        } else {
            noquery
        }
        if (decoded.indexOf('\u0000') >= 0) return ""
        var clean = decoded.replace('\\', '/')
        while (clean.startsWith("/")) clean = clean.substring(1)
        while (clean.startsWith("./")) clean = clean.substring(2)
        val parts = ArrayList<String>()
        for (seg in clean.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    fun lookupnormalized(key: String): asarentry? {
        if (key.isEmpty()) return null
        entries[key]?.let { return it }
        val folded = lowermap[key.lowercase(Locale.ROOT)] ?: return null
        return entries[folded]
    }

    fun lookup(path: String): asarentry? = lookupnormalized(normalize(path))

    fun existsnormalized(key: String): Boolean = lookupnormalized(key) != null

    fun exists(path: String): Boolean = lookup(path) != null

    fun readbytesnormalized(key: String): ByteArray? {
        val entry = lookupnormalized(key) ?: return null
        if (entry.size < 0L || entry.size > 32L * 1024L * 1024L) return null
        val out = ByteArray(entry.size.toInt())
        readfully(baseoffset + entry.offset, out)
        return out
    }

    fun readbytes(path: String): ByteArray? = readbytesnormalized(normalize(path))

    fun readtextnormalized(key: String): String? {
        val bytes = readbytesnormalized(key) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    fun readtext(path: String): String? = readtextnormalized(normalize(path))

    fun openstream(entry: asarentry, start: Long, length: Long): InputStream {
        if (start < 0L || length < 0L || start > entry.size || length > entry.size - start) {
            throw IllegalArgumentException("Invalid stream range")
        }
        return channelstream(channel, baseoffset + entry.offset + start, length)
    }

    fun filecount(): Int = entries.size

    override fun close() {
        runCatching { channel.close() }
    }

    companion object {
        private val badpctregex = Regex("%(?![0-9A-Fa-f]{2})")

        fun mimetype(path: String): String {
            return when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "html", "htm" -> "text/html"
                "js", "mjs" -> "application/javascript"
                "css" -> "text/css"
                "json" -> "application/json"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                "svg" -> "image/svg+xml"
                "ogg" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "m4a" -> "audio/mp4"
                "mp4" -> "video/mp4"
                "webm" -> "video/webm"
                "ttf" -> "font/ttf"
                "otf" -> "font/otf"
                "woff" -> "font/woff"
                "woff2" -> "font/woff2"
                "ks", "tjs", "txt" -> "text/plain"
                else -> "application/octet-stream"
            }
        }

        fun istextmime(mime: String): Boolean {
            return mime.startsWith("text/") || mime == "application/javascript" || mime == "application/json"
        }
    }
}

private class channelstream(
    private val channel: FileChannel,
    private var position: Long,
    private var remaining: Long
) : InputStream() {
    private val one = ByteArray(1)

    override fun read(): Int {
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining <= 0L) return -1
        val toread = minOf(len.toLong(), remaining).toInt()
        val bb = ByteBuffer.wrap(b, off, toread)
        val n = channel.read(bb, position)
        if (n <= 0) return -1
        position += n.toLong()
        remaining -= n.toLong()
        return n
    }
}
