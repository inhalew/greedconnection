package com.greedconnection

import android.util.Log
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class asarserver(
    private val reader: asarreader,
    private val patchhtml: (String, String) -> String
) : Closeable {
    private val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    private val pool = ThreadPoolExecutor(
        6,
        16,
        30L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(64)
    ).apply { allowCoreThreadTimeOut(true) }
    private val activesockets = ConcurrentHashMap.newKeySet<Socket>()
    private val running = AtomicBoolean(true)
    val port: Int = socket.localPort
    val token: String = maketoken()

    init {
        Thread({ acceptloop() }, "greedhttp").apply {
            isDaemon = true
            start()
        }
    }

    private fun maketoken(): String {
        val raw = ByteArray(16)
        SecureRandom().nextBytes(raw)
        val sb = StringBuilder(32)
        for (b in raw) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun acceptloop() {
        while (running.get() && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (t: Throwable) {
                if (!running.get() || socket.isClosed) break
                continue
            }
            if (!running.get()) {
                runCatching { client.close() }
                break
            }
            runCatching { pool.execute(clienttask(client) { handle(client) }) }.onFailure {
                runCatching { client.close() }
            }
        }
    }

    private fun readboundedline(input: InputStream, maxbytes: Int): String? {
        val buf = ByteArray(256)
        var out = ByteArray(0)
        var len = 0
        while (true) {
            val b = input.read()
            if (b < 0) return if (len == 0) null else String(out, 0, len, Charsets.ISO_8859_1)
            if (b == '\n'.code) {
                val trim = if (len > 0 && out[len - 1] == '\r'.code.toByte()) len - 1 else len
                return String(out, 0, trim, Charsets.ISO_8859_1)
            }
            if (len >= maxbytes) return null
            if (len == out.size) {
                val next = ByteArray(if (out.isEmpty()) buf.size else minOf(out.size * 2, maxbytes))
                System.arraycopy(out, 0, next, 0, len)
                out = next
            }
            out[len++] = b.toByte()
        }
    }

    private fun handle(client: Socket) {
        activesockets.add(client)
        try {
            client.use { s ->
                runCatching {
                    s.soTimeout = 5000
                    val input = BufferedInputStream(s.getInputStream(), 4096)
                    val out = s.getOutputStream()
                    val reqline = readboundedline(input, 8192)
                    if (reqline == null) {
                        writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }
                    val parts = reqline.split(' ')
                    if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) {
                        writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }
                    val method = parts[0]
                    val rawtarget = parts[1]
                    if (method != "GET" && method != "HEAD") {
                        writehead(out, "405 Method Not Allowed", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }

                    var rangeheader: String? = null
                    var hostheader: String? = null
                    var originheader: String? = null
                    var headcount = 0
                    while (true) {
                        val line = readboundedline(input, 8192)
                        if (line == null) {
                            writehead(out, "431 Request Header Fields Too Large", "text/plain; charset=utf-8", 0L, null)
                            out.flush()
                            return
                        }
                        if (line.isEmpty()) break
                        headcount += 1
                        if (headcount > 64) {
                            writehead(out, "431 Request Header Fields Too Large", "text/plain; charset=utf-8", 0L, null)
                            out.flush()
                            return
                        }
                        val colon = line.indexOf(':')
                        if (colon <= 0) continue
                        val hname = line.substring(0, colon).trim()
                        val hval = line.substring(colon + 1).trim()
                        when {
                            hname.equals("Range", ignoreCase = true) -> rangeheader = hval
                            hname.equals("Host", ignoreCase = true) -> hostheader = hval
                            hname.equals("Origin", ignoreCase = true) -> originheader = hval
                        }
                    }

                    val expectedhost = "127.0.0.1:$port"
                    if (hostheader != null && !hostheader.equals(expectedhost, ignoreCase = true)) {
                        writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }
                    if (originheader != null && !originheader.equals("http://$expectedhost", ignoreCase = true) && originheader != "null") {
                        writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }

                    val prefix = "/$token"
                    val noquery = rawtarget.substringBefore('?').substringBefore('#')
                    val subpath = when {
                        noquery == prefix || noquery == "$prefix/" -> ""
                        noquery.startsWith("$prefix/") -> rawtarget.substring(prefix.length + 1)
                        else -> {
                            writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null)
                            out.flush()
                            return
                        }
                    }

                    s.soTimeout = 15000
                    val clean = reader.normalize(subpath).ifEmpty { "index.html" }
                    val entry = reader.lookup(clean)
                    if (entry == null) {
                        writehead(out, "404 Not Found", "text/plain; charset=utf-8", 0L, null)
                        out.flush()
                        return
                    }

                    if (clean.equals("index.html", ignoreCase = true)) {
                        val bytes = patchhtml(reader.readtext(clean).orEmpty(), token).toByteArray(Charsets.UTF_8)
                        writehead(out, "200 OK", "text/html; charset=utf-8", bytes.size.toLong(), null)
                        if (method != "HEAD") out.write(bytes)
                        out.flush()
                        return
                    }

                    val mime = asarreader.mimetype(clean)
                    val contenttype = if (asarreader.istextmime(mime)) "$mime; charset=utf-8" else mime

                    if (rangeheader != null) {
                        if (!rangeheader.startsWith("bytes=", ignoreCase = true) || entry.size <= 0L) {
                            writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */${entry.size}")
                            out.flush()
                            return
                        }
                        val spec = rangeheader.substring(6).substringBefore(',').trim()
                        val dash = spec.indexOf('-')
                        if (dash < 0) {
                            writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */${entry.size}")
                            out.flush()
                            return
                        }
                        val total = entry.size
                        val p0 = spec.substring(0, dash).trim()
                        val p1 = spec.substring(dash + 1).trim()
                        val start: Long
                        val end: Long
                        if (p0.isEmpty()) {
                            val suffix = p1.toLongOrNull() ?: -1L
                            if (suffix <= 0L) {
                                writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */$total")
                                out.flush()
                                return
                            }
                            start = (total - suffix).coerceAtLeast(0L)
                            end = total - 1L
                        } else {
                            start = p0.toLongOrNull() ?: -1L
                            end = if (p1.isEmpty()) {
                                total - 1L
                            } else {
                                (p1.toLongOrNull() ?: -1L).coerceAtMost(total - 1L)
                            }
                        }
                        if (start < 0L || end < start || start >= total) {
                            writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */$total")
                            out.flush()
                            return
                        }
                        val len = end - start + 1L
                        writehead(out, "206 Partial Content", contenttype, len, "bytes $start-$end/$total")
                        if (method != "HEAD") stream(out, entry, start, len)
                        out.flush()
                        return
                    }

                    writehead(out, "200 OK", contenttype, entry.size, null)
                    if (method != "HEAD") stream(out, entry, 0L, entry.size)
                    out.flush()
                }.onFailure { t ->
                    if (running.get()) {
                        Log.w("greedhttp", "handle failed: ${t.javaClass.simpleName}")
                    }
                }
            }
        } finally {
            activesockets.remove(client)
        }
    }

    private fun writehead(
        out: OutputStream,
        status: String,
        contenttype: String,
        length: Long,
        contentrange: String?
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append("\r\n")
        sb.append("Content-Type: ").append(contenttype).append("\r\n")
        sb.append("Content-Length: ").append(length).append("\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Content-Security-Policy: default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; style-src 'self' 'unsafe-inline' data: blob:; img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data: blob:; worker-src 'self' blob:; connect-src 'self' data: blob:; frame-ancestors 'none'; base-uri 'self'\r\n")
        sb.append("Cache-Control: no-store\r\n")
        if (contentrange != null) {
            sb.append("Content-Range: ").append(contentrange).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
    }

    private fun stream(out: OutputStream, entry: asarentry, start: Long, length: Long) {
        val buf = ByteArray(32768)
        reader.openstream(entry, start, length).use { input ->
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
    }

    override fun close() {
        running.set(false)
        runCatching { socket.close() }
        for (s in activesockets) {
            runCatching { s.close() }
        }
        for (task in pool.shutdownNow()) {
            if (task is clienttask) runCatching { task.sock.close() }
        }
        runCatching { pool.awaitTermination(500L, TimeUnit.MILLISECONDS) }
    }
}

private class clienttask(val sock: Socket, private val action: () -> Unit) : Runnable {
    override fun run() = action()
}
