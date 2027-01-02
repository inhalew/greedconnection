package com.greedconnection

import android.util.Log
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class asarserver(
    private val reader: asarreader,
    private val patchhtml: (String, String) -> String
) : Closeable {
    private val socket = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
    private val pool = ThreadPoolExecutor(
        8,
        64,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue()
    ).apply { allowCoreThreadTimeOut(true) }
    private val streambuf = ThreadLocal.withInitial { ByteArray(65536) }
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
                runCatching { Thread.sleep(20L) }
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

    private fun readboundedline(input: InputStream, scratch: linebuf, maxbytes: Int): lineresult {
        var len = 0
        var arr = scratch.data
        while (true) {
            val b = input.read()
            if (b < 0) {
                return if (len == 0) lineresult(lineeof, "") else lineresult(linetrunc, "")
            }
            if (b == '\n'.code) {
                val trim = if (len > 0 && arr[len - 1] == '\r'.code.toByte()) len - 1 else len
                return lineresult(lineok, String(arr, 0, trim, Charsets.ISO_8859_1))
            }
            if (len >= maxbytes) return lineresult(linetoolong, "")
            if (len == arr.size) {
                arr = arr.copyOf(minOf(arr.size * 2, maxbytes))
                scratch.data = arr
            }
            arr[len++] = b.toByte()
        }
    }

    private fun hasclosetoken(value: String): Boolean {
        for (part in value.split(',')) {
            if (part.trim().equals("close", ignoreCase = true)) return true
        }
        return false
    }

    private fun handle(client: Socket) {
        activesockets.add(client)
        try {
            client.use { s ->
                runCatching {
                    s.tcpNoDelay = true
                    val input = BufferedInputStream(s.getInputStream(), 8192)
                    val out = s.getOutputStream()
                    val scratch = linebuf(ByteArray(512))
                    val expectedhost = "127.0.0.1:$port"
                    val expectedorigin = "http://$expectedhost"
                    val prefix = "/$token"
                    var handled = 0

                    while (running.get() && handled < 64) {
                        s.soTimeout = 10000
                        var reqres = try {
                            readboundedline(input, scratch, 8192)
                        } catch (e: SocketTimeoutException) {
                            break
                        }
                        if (reqres.status == lineok && reqres.text.isEmpty()) {
                            reqres = try {
                                readboundedline(input, scratch, 8192)
                            } catch (e: SocketTimeoutException) {
                                break
                            }
                        }
                        when (reqres.status) {
                            lineeof -> break
                            linetoolong -> {
                                writehead(out, "414 URI Too Long", "text/plain; charset=utf-8", 0L, null, false, false, false)
                                out.flush()
                                break
                            }
                            linetrunc -> {
                                writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                                out.flush()
                                break
                            }
                        }
                        val reqline = reqres.text
                        if (reqline.isEmpty()) {
                            writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        handled += 1

                        val parts = reqline.split(' ')
                        if (parts.size != 3 || (parts[2] != "HTTP/1.1" && parts[2] != "HTTP/1.0")) {
                            writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        val method = parts[0]
                        val rawtarget = parts[1]
                        val httpver = parts[2]
                        if (method != "GET" && method != "HEAD") {
                            writehead(out, "405 Method Not Allowed", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }

                        var rangeheader: String? = null
                        var hostheader: String? = null
                        var originheader: String? = null
                        var hostseen = false
                        var originseen = false
                        var connclose = false
                        var headcount = 0
                        var headerr = 0
                        while (true) {
                            val hres = try {
                                readboundedline(input, scratch, 8192)
                            } catch (e: SocketTimeoutException) {
                                headerr = -1
                                break
                            }
                            if (hres.status == linetoolong) {
                                headerr = 431
                                break
                            }
                            if (hres.status != lineok) {
                                headerr = 400
                                break
                            }
                            val line = hres.text
                            if (line.isEmpty()) break
                            headcount += 1
                            if (headcount > 64) {
                                headerr = 431
                                break
                            }
                            val colon = line.indexOf(':')
                            if (colon <= 0) {
                                headerr = 400
                                break
                            }
                            val hname = line.substring(0, colon).trim()
                            val hval = line.substring(colon + 1).trim()
                            when {
                                hname.equals("Range", ignoreCase = true) -> rangeheader = hval
                                hname.equals("Host", ignoreCase = true) -> {
                                    if (hostseen) {
                                        headerr = 400
                                        break
                                    }
                                    hostseen = true
                                    hostheader = hval
                                }
                                hname.equals("Origin", ignoreCase = true) -> {
                                    if (originseen) {
                                        headerr = 403
                                        break
                                    }
                                    originseen = true
                                    originheader = hval
                                }
                                hname.equals("Connection", ignoreCase = true) -> {
                                    if (hasclosetoken(hval)) connclose = true
                                }
                                hname.equals("Transfer-Encoding", ignoreCase = true) -> {
                                    headerr = 400
                                    break
                                }
                                hname.equals("Content-Length", ignoreCase = true) -> {
                                    val cl = hval.toLongOrNull()
                                    if (cl == null || cl != 0L) {
                                        headerr = 400
                                        break
                                    }
                                }
                            }
                        }
                        if (headerr == -1) break
                        if (headerr == 431) {
                            writehead(out, "431 Request Header Fields Too Large", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        if (headerr == 400) {
                            writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        if (headerr == 403) {
                            writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        if (httpver == "HTTP/1.1" && hostheader == null) {
                            writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        if (hostheader != null && !hostheader.equals(expectedhost, ignoreCase = true)) {
                            writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }
                        if (originheader != null && !originheader.equals(expectedorigin, ignoreCase = true) && originheader != "null") {
                            writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }

                        val wantkeepalive = handled < 64 &&
                            httpver == "HTTP/1.1" &&
                            !connclose &&
                            pool.activeCount < 40

                        val noquery = rawtarget.substringBefore('?').substringBefore('#')
                        val subpath = when {
                            noquery == prefix || noquery == "$prefix/" -> ""
                            noquery.startsWith("$prefix/") -> rawtarget.substring(prefix.length + 1)
                            else -> {
                                writehead(out, "403 Forbidden", "text/plain; charset=utf-8", 0L, null, false, false, false)
                                out.flush()
                                break
                            }
                        }
                        if (subpath.indexOf('\u0000') >= 0 || subpath.contains("%00", ignoreCase = true)) {
                            writehead(out, "400 Bad Request", "text/plain; charset=utf-8", 0L, null, false, false, false)
                            out.flush()
                            break
                        }

                        s.soTimeout = 15000
                        val clean = reader.normalize(subpath).ifEmpty { "index.html" }
                        val entry = reader.lookupnormalized(clean)
                        if (entry == null) {
                            writehead(out, "404 Not Found", "text/plain; charset=utf-8", 0L, null, wantkeepalive, false, false)
                            out.flush()
                            if (!wantkeepalive) break
                            continue
                        }

                        if (clean.equals("index.html", ignoreCase = true)) {
                            val bytes = patchhtml(reader.readtextnormalized(clean).orEmpty(), token).toByteArray(Charsets.UTF_8)
                            writehead(out, "200 OK", "text/html; charset=utf-8", bytes.size.toLong(), null, wantkeepalive, false, false)
                            if (method != "HEAD") out.write(bytes)
                            out.flush()
                            if (!wantkeepalive) break
                            continue
                        }

                        val mime = asarreader.mimetype(clean)
                        val contenttype = if (asarreader.istextmime(mime)) "$mime; charset=utf-8" else mime

                        if (rangeheader != null) {
                            if (!rangeheader.startsWith("bytes=", ignoreCase = true) || entry.size <= 0L) {
                                writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */${entry.size}", wantkeepalive, false, false)
                                out.flush()
                                if (!wantkeepalive) break
                                continue
                            }
                            val spec = rangeheader.substring(6).substringBefore(',').trim()
                            val dash = spec.indexOf('-')
                            if (dash < 0) {
                                writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */${entry.size}", wantkeepalive, false, false)
                                out.flush()
                                if (!wantkeepalive) break
                                continue
                            }
                            val total = entry.size
                            val p0 = spec.substring(0, dash).trim()
                            val p1 = spec.substring(dash + 1).trim()
                            if (p0.startsWith('+') || p1.startsWith('+')) {
                                writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */$total", wantkeepalive, false, false)
                                out.flush()
                                if (!wantkeepalive) break
                                continue
                            }
                            val start: Long
                            val end: Long
                            if (p0.isEmpty()) {
                                val suffix = p1.toLongOrNull() ?: -1L
                                if (suffix <= 0L) {
                                    writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */$total", wantkeepalive, false, false)
                                    out.flush()
                                    if (!wantkeepalive) break
                                    continue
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
                                writehead(out, "416 Range Not Satisfiable", "text/plain; charset=utf-8", 0L, "bytes */$total", wantkeepalive, false, false)
                                out.flush()
                                if (!wantkeepalive) break
                                continue
                            }
                            val len = end - start + 1L
                            writehead(out, "206 Partial Content", contenttype, len, "bytes $start-$end/$total", wantkeepalive, true, true)
                            val ok = if (method != "HEAD") stream(out, entry, start, len) else true
                            out.flush()
                            if (!ok || !wantkeepalive) break
                            continue
                        }

                        writehead(out, "200 OK", contenttype, entry.size, null, wantkeepalive, true, true)
                        val ok = if (method != "HEAD") stream(out, entry, 0L, entry.size) else true
                        out.flush()
                        if (!ok || !wantkeepalive) break
                    }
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
        contentrange: String?,
        keepalive: Boolean,
        cacheable: Boolean,
        acceptranges: Boolean
    ) {
        val sb = StringBuilder(384)
        sb.append("HTTP/1.1 ").append(status).append("\r\n")
        sb.append("Content-Type: ").append(contenttype).append("\r\n")
        sb.append("Content-Length: ").append(length).append("\r\n")
        if (acceptranges) {
            sb.append("Accept-Ranges: bytes\r\n")
        }
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("Content-Security-Policy: default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; style-src 'self' 'unsafe-inline' data: blob:; img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data: blob:; worker-src 'self' blob:; connect-src 'self' data: blob:; frame-ancestors 'none'; base-uri 'self'\r\n")
        if (cacheable) {
            sb.append("Cache-Control: private, max-age=3600\r\n")
        } else {
            sb.append("Cache-Control: no-store\r\n")
        }
        if (contentrange != null) {
            sb.append("Content-Range: ").append(contentrange).append("\r\n")
        }
        if (keepalive) {
            sb.append("Connection: keep-alive\r\nKeep-Alive: timeout=5, max=64\r\n\r\n")
        } else {
            sb.append("Connection: close\r\n\r\n")
        }
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
    }

    private fun stream(out: OutputStream, entry: asarentry, start: Long, length: Long): Boolean {
        val buf = streambuf.get() ?: ByteArray(65536)
        var written = 0L
        reader.openstream(entry, start, length).use { input ->
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                written += n.toLong()
            }
        }
        return written == length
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
    }

    companion object {
        private const val lineok = 0
        private const val lineeof = 1
        private const val linetoolong = 2
        private const val linetrunc = 3
    }
}

private class linebuf(var data: ByteArray)

private class lineresult(val status: Int, val text: String)

private class clienttask(val sock: Socket, private val action: () -> Unit) : Runnable {
    override fun run() = action()
}
