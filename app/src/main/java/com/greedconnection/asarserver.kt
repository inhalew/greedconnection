package com.greedconnection

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class asarserver(
    private val reader: asarreader,
    private val patchhtml: (String) -> String
) : Closeable {
    private val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    private val pool = ThreadPoolExecutor(
        2,
        12,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue()
    ).apply { allowCoreThreadTimeOut(true) }
    private val running = AtomicBoolean(true)
    val port: Int = socket.localPort

    init {
        Thread({ acceptloop() }, "greedhttp").apply {
            isDaemon = true
            start()
        }
    }

    private fun acceptloop() {
        while (running.get() && !socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            if (!running.get()) {
                runCatching { client.close() }
                break
            }
            runCatching { pool.execute(clienttask(client) { handle(client) }) }.onFailure {
                runCatching { client.close() }
            }
        }
    }

    private fun handle(client: Socket) {
        client.use { s ->
            runCatching {
                s.soTimeout = 15000
                val br = BufferedReader(InputStreamReader(BufferedInputStream(s.getInputStream()), Charsets.UTF_8))
                val reqline = br.readLine() ?: return
                val parts = reqline.split(' ')
                if (parts.size < 2) return
                val method = parts[0]
                val rawtarget = parts[1]

                var rangeheader: String? = null
                while (true) {
                    val line = br.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeheader = line.substringAfter(':').trim()
                    }
                }

                val out = s.getOutputStream()
                val rawpath = rawtarget.trimStart('/').ifEmpty { "index.html" }
                val clean = reader.normalize(rawpath)
                val entry = reader.lookup(clean)
                if (entry == null) {
                    writehead(out, "404 Not Found", "text/plain; charset=utf-8", 0L, null)
                    out.flush()
                    return
                }

                if (clean.equals("index.html", ignoreCase = true)) {
                    val bytes = patchhtml(reader.readtext(clean).orEmpty()).toByteArray(Charsets.UTF_8)
                    writehead(out, "200 OK", "text/html; charset=utf-8", bytes.size.toLong(), null)
                    if (method != "HEAD") out.write(bytes)
                    out.flush()
                    return
                }

                val mime = asarreader.mimetype(clean)
                val contenttype = if (asarreader.istextmime(mime)) "$mime; charset=utf-8" else mime

                if (rangeheader != null && rangeheader.startsWith("bytes=") && entry.size > 0L) {
                    val spec = rangeheader.removePrefix("bytes=").substringBefore(',')
                    val rp = spec.split('-', limit = 2)
                    val total = entry.size
                    val p0 = rp.getOrNull(0).orEmpty().trim()
                    val p1 = rp.getOrNull(1).orEmpty().trim()
                    val start = if (p0.isEmpty()) {
                        val suffix = p1.toLongOrNull() ?: 0L
                        if (suffix > 0L) (total - suffix).coerceAtLeast(0L) else -1L
                    } else {
                        p0.toLongOrNull() ?: -1L
                    }
                    val end = if (p0.isEmpty()) {
                        total - 1L
                    } else if (p1.isEmpty()) {
                        total - 1L
                    } else {
                        (p1.toLongOrNull() ?: -1L).coerceAtMost(total - 1L)
                    }
                    if (start in 0..end && end < total) {
                        val len = end - start + 1L
                        writehead(out, "206 Partial Content", contenttype, len, "bytes $start-$end/$total")
                        if (method != "HEAD") stream(out, entry, start, len)
                        out.flush()
                        return
                    }
                }

                writehead(out, "200 OK", contenttype, entry.size, null)
                if (method != "HEAD") stream(out, entry, 0L, entry.size)
                out.flush()
            }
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
        sb.append("Access-Control-Allow-Origin: *\r\n")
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
        for (task in pool.shutdownNow()) {
            if (task is clienttask) runCatching { task.sock.close() }
        }
    }
}

private class clienttask(val sock: Socket, private val action: () -> Unit) : Runnable {
    override fun run() = action()
}
