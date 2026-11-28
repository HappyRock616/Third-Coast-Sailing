package com.thirdcoastsailing.app.watch

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/*
 * Garmin watch link through Gadgetbridge: a tiny HTTP server for the watch app's requests (PROTOCOL.md 9.1), which
 * Gadgetbridge's Internet Helper sends to http://127.0.0.1:52741/tcs (52742 if that port is taken). It listens on
 * 127.0.0.1 only, so nothing off the phone can reach it; WatchGb checks every request, because apps on the phone can.
 * One POST path, bodies up to 4 KB, short timeouts, one request per connection. Plain Java sockets, no library.
 */
class WatchServer(private val handle: (String) -> WatchGb.Reply) {

    data class Request(val method: String, val path: String, val body: String)

    /** The request body is over WatchGb.MAX_BODY (answered 413). */
    class TooBig : Exception()

    companion object {
        private const val HEAD_MAX = 8192
        private const val TIMEOUT_MS = 5000

        /** Read one HTTP/1.1 request; null if it is malformed or cut short. */
        fun read(input: InputStream): Request? {
            val head = ByteArrayOutputStream()
            var last4 = 0
            while (true) {
                val b = input.read()
                if (b < 0) return null
                head.write(b)
                last4 = (last4 shl 8) or b
                if (last4 == 0x0D0A0D0A) break
                if (head.size() > HEAD_MAX) return null
            }
            val lines = head.toString(Charsets.ISO_8859_1.name()).split("\r\n")
            val start = lines[0].split(' ')
            if (start.size < 3) return null
            val headers = HashMap<String, String>()
            for (l in lines.drop(1)) {
                val i = l.indexOf(':')
                if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
            }
            val body = if (headers["transfer-encoding"]?.lowercase()?.contains("chunked") == true) chunked(input) ?: return null
            else {
                val n = headers["content-length"]?.toIntOrNull() ?: 0
                if (n < 0) return null
                if (n > WatchGb.MAX_BODY) throw TooBig()
                readN(input, n) ?: return null
            }
            return Request(start[0], start[1], String(body, Charsets.UTF_8))
        }

        /** The response bytes: status line, JSON headers, body. */
        fun response(r: WatchGb.Reply): ByteArray {
            val body = r.body.toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 ${r.status} ${reason(r.status)}\r\nContent-Type: application/json\r\n" +
                "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
            return head.toByteArray(Charsets.ISO_8859_1) + body
        }

        private fun reason(code: Int) = when (code) {
            200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; 405 -> "Method Not Allowed"
            413 -> "Payload Too Large"; 503 -> "Service Unavailable"; else -> "Error"
        }

        private fun readN(input: InputStream, n: Int): ByteArray? {
            val b = ByteArray(n)
            var o = 0
            while (o < n) {
                val r = input.read(b, o, n - o)
                if (r < 0) return null
                o += r
            }
            return b
        }

        private fun readLine(input: InputStream): String? {
            val b = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (c == '\n'.code) return b.toString().trimEnd('\r')
                b.append(c.toChar())
                if (b.length > 200) return null
            }
        }

        private fun chunked(input: InputStream): ByteArray? {
            val out = ByteArrayOutputStream()
            while (true) {
                val size = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: return null
                if (size == 0) {
                    while (true) { if ((readLine(input) ?: return null).isEmpty()) break }   // trailers
                    return out.toByteArray()
                }
                if (size < 0 || out.size() + size > WatchGb.MAX_BODY) throw TooBig()
                out.write(readN(input, size) ?: return null)
                readLine(input) ?: return null                                               // the CRLF after a chunk
            }
        }
    }

    /** The port it listens on, 0 when stopped. */
    var port = 0
        private set
    private var socket: ServerSocket? = null
    private var workers: ExecutorService? = null

    val running get() = socket?.isClosed == false

    /** Listen on 127.0.0.1:52741, or 52742 if that is taken. False when neither is free. */
    fun start(): Boolean {
        if (running) return true
        val loopback = InetAddress.getByName("127.0.0.1")
        for (p in listOf(WatchGb.PORT, WatchGb.PORT_FALLBACK)) {
            val s = runCatching { ServerSocket(p, 8, loopback) }.getOrNull() ?: continue
            val w = Executors.newFixedThreadPool(2)
            socket = s; workers = w; port = p
            thread(name = "TcsWatchServer", isDaemon = true) {
                while (!s.isClosed) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    runCatching { w.execute { serve(c) } }.onFailure { runCatching { c.close() } }
                }
            }
            return true
        }
        return false
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        workers?.shutdownNow()
        workers = null
        port = 0
    }

    private fun serve(c: Socket) {
        c.use { sock ->
            sock.soTimeout = TIMEOUT_MS
            val reply = try {
                val r = read(sock.getInputStream())
                when {
                    r == null -> WatchGb.Reply(400)
                    r.method != "POST" -> WatchGb.Reply(405)
                    r.path.substringBefore('?') != WatchGb.PATH -> WatchGb.Reply(404)
                    else -> handle(r.body)
                }
            } catch (e: TooBig) {
                WatchGb.Reply(413)
            } catch (e: Exception) {
                return                                                   // timed out or hung up: just close
            }
            runCatching { sock.getOutputStream().apply { write(response(reply)); flush() } }
        }
    }
}
