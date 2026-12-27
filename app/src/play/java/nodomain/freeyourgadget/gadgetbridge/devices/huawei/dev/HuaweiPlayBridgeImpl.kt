/*  Copyright (C) 2026 UltimateGadget contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.slf4j.LoggerFactory
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `play`-flavor implementation of [HuaweiPlayBridgePlatform]:
 *  - Fetches custom store catalogs and `.bin` packages via OkHttp (32 MB safety cap).
 *  - Runs a loopback-only (`127.0.0.1`) HTTP + SSE bridge server protected by constant-time
 *    Bearer token authentication for Termux / local scripts / companion tools.
 */
object HuaweiPlayBridgeImpl : HuaweiPlayBridgePlatform {
    private val LOG = LoggerFactory.getLogger(HuaweiPlayBridgeImpl::class.java)

    private const val MAX_FETCH_BYTES = 32 * 1024 * 1024
    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_JSON_BODY_BYTES = 64 * 1024
    private const val MAX_FILE_JSON_BODY_BYTES = 6 * 1024 * 1024
    private const val MAX_FILE_DECODED_BYTES = 4 * 1024 * 1024
    private const val MAX_BIN_BODY_BYTES = 8 * 1024 * 1024

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val serverLock = Any()
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var serverPort: Int = 0
    private var authTokenBytes: ByteArray = ByteArray(0)
    private var activeDelegate: HuaweiLocalBridgeDelegate? = null
    private var acceptExecutor: ExecutorService? = null
    private var workerExecutor: ExecutorService? = null
    private var keepaliveExecutor: ScheduledExecutorService? = null
    private val sseClients = CopyOnWriteArrayList<SseClient>()

    private class SseClient(val socket: Socket, val out: OutputStream) {
        @Synchronized
        fun writeRaw(bytes: ByteArray): Boolean {
            return try {
                out.write(bytes)
                out.flush()
                true
            } catch (_: IOException) {
                close()
                false
            }
        }

        fun close() {
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }
    }

    override val isNetworkSupported: Boolean = true

    override fun fetchBytes(url: String, onProgress: ((Int) -> Unit)?): ByteArray {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "UltimateGadget-HuaweiStore/1.0")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${resp.message}")
            }
            val body = resp.body ?: throw IOException("Empty HTTP response body")
            val contentLength = body.contentLength()
            if (contentLength > MAX_FETCH_BYTES) {
                throw IOException("Download exceeds 32 MB limit")
            }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > MAX_FETCH_BYTES) {
                        throw IOException("Download exceeds 32 MB limit")
                    }
                    out.write(buf, 0, read)
                    if (contentLength > 0 && onProgress != null) {
                        val pct = ((total * 100L) / contentLength).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
            onProgress?.invoke(100)
            return out.toByteArray()
        }
    }

    override fun startLocalServer(port: Int, token: String, delegate: HuaweiLocalBridgeDelegate): Boolean {
        if (token.isBlank()) {
            LOG.warn("Refusing to start local P2P server with empty token")
            return false
        }
        synchronized(serverLock) {
            if (running.get() && serverPort == port) {
                authTokenBytes = token.toByteArray(StandardCharsets.UTF_8)
                activeDelegate = delegate
                return true
            }
            stopLocalServerLocked()
            return try {
                // Strictly bind loopback only (never 0.0.0.0).
                val socket = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                serverPort = port
                authTokenBytes = token.toByteArray(StandardCharsets.UTF_8)
                activeDelegate = delegate
                running.set(true)

                val acceptPool = Executors.newSingleThreadExecutor()
                val workers = Executors.newCachedThreadPool()
                val keepalive = Executors.newSingleThreadScheduledExecutor()
                acceptExecutor = acceptPool
                workerExecutor = workers
                keepaliveExecutor = keepalive

                keepalive.scheduleAtFixedRate({
                    if (!running.get()) return@scheduleAtFixedRate
                    val ping = ": keepalive\n\n".toByteArray(StandardCharsets.UTF_8)
                    val dead = ArrayList<SseClient>()
                    for (client in sseClients) {
                        if (!client.writeRaw(ping)) dead.add(client)
                    }
                    if (dead.isNotEmpty()) sseClients.removeAll(dead.toSet())
                }, 20, 20, TimeUnit.SECONDS)

                acceptPool.execute { acceptLoop(socket, workers) }
                LOG.info("Huawei local P2P HTTP/SSE server listening on 127.0.0.1:{}", port)
                true
            } catch (e: Exception) {
                LOG.error("Failed to start Huawei local P2P server on port {}", port, e)
                stopLocalServerLocked()
                false
            }
        }
    }

    override fun stopLocalServer() {
        synchronized(serverLock) {
            stopLocalServerLocked()
        }
    }

    private fun stopLocalServerLocked() {
        running.set(false)
        for (client in sseClients) {
            client.close()
        }
        sseClients.clear()
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        serverPort = 0
        activeDelegate = null
        keepaliveExecutor?.shutdownNow()
        keepaliveExecutor = null
        acceptExecutor?.shutdownNow()
        acceptExecutor = null
        workerExecutor?.shutdownNow()
        workerExecutor = null
    }

    override fun isLocalServerRunning(): Boolean = running.get()

    override fun pushSseEvent(eventName: String, jsonData: String) {
        if (!running.get() || sseClients.isEmpty()) return
        val safeEvent = eventName.replace("\r", "").replace("\n", "")
        val safeData = jsonData.replace("\r", "").replace("\n", " ")
        val frame = "event: $safeEvent\ndata: $safeData\n\n".toByteArray(StandardCharsets.UTF_8)
        val dead = ArrayList<SseClient>()
        for (client in sseClients) {
            if (!client.writeRaw(frame)) dead.add(client)
        }
        if (dead.isNotEmpty()) sseClients.removeAll(dead.toSet())
    }

    private fun acceptLoop(server: ServerSocket, workers: ExecutorService) {
        while (running.get() && !server.isClosed) {
            try {
                val client = server.accept()
                workers.execute { handleClient(client) }
            } catch (_: IOException) {
                if (running.get()) {
                    LOG.debug("Accept loop interrupted")
                }
                break
            }
        }
    }

    private fun handleClient(socket: Socket) {
        var keepOpenForSse = false
        try {
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val out = BufferedOutputStream(socket.getOutputStream())
            val req = readHttpRequest(input) ?: run {
                writeJson(out, 400, errorJson("Malformed HTTP request"))
                return
            }
            val expectedToken = authTokenBytes
            if (!isAuthorized(req.headers, req.query, expectedToken)) {
                writeJson(out, 401, errorJson("Unauthorized"))
                return
            }
            val delegate = activeDelegate ?: run {
                writeJson(out, 503, errorJson("Bridge service unavailable"))
                return
            }

            when {
                req.method == "GET" && req.path == "/v1/status" -> {
                    writeJson(out, 200, delegate.getStatusJson())
                }
                req.method == "GET" && req.path == "/v1/messages" -> {
                    val since = req.query["since"]?.toLongOrNull() ?: 0L
                    writeJson(out, 200, delegate.getMessagesJson(since))
                }
                req.method == "GET" && req.path == "/v1/events" -> {
                    socket.soTimeout = 0
                    val headers = ("HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/event-stream; charset=utf-8\r\n" +
                        "Cache-Control: no-cache\r\n" +
                        "Connection: keep-alive\r\n\r\n").toByteArray(StandardCharsets.UTF_8)
                    val client = SseClient(socket, out)
                    if (client.writeRaw(headers) && client.writeRaw(": connected\n\n".toByteArray(StandardCharsets.UTF_8))) {
                        sseClients.add(client)
                        keepOpenForSse = true
                    }
                }
                req.method == "POST" && req.path == "/v1/p2p/send" -> {
                    handleP2PSend(req, delegate, out)
                }
                req.method == "POST" && req.path == "/v1/p2p/ping" -> {
                    handleP2PPing(req, delegate, out)
                }
                req.method == "POST" && req.path == "/v1/p2p/file" -> {
                    handleP2PFile(req, delegate, out)
                }
                req.method == "POST" && req.path == "/v1/apps/install" -> {
                    handleInstallApp(req, delegate, out)
                }
                else -> {
                    writeJson(out, 404, errorJson("Unknown endpoint: ${req.method} ${req.path}"))
                }
            }
        } catch (e: BodyTooLargeException) {
            try {
                writeJson(BufferedOutputStream(socket.getOutputStream()), 413, errorJson(e.message ?: "Payload too large"))
            } catch (_: IOException) {
            }
        } catch (e: Exception) {
            LOG.debug("Local P2P HTTP handler error: {}", e.message)
            try {
                writeJson(BufferedOutputStream(socket.getOutputStream()), 500, errorJson(e.message ?: "Internal error"))
            } catch (_: IOException) {
            }
        } finally {
            if (!keepOpenForSse) {
                try {
                    socket.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    private fun handleP2PSend(req: HttpReq, delegate: HuaweiLocalBridgeDelegate, out: OutputStream) {
        if (req.body.size > MAX_JSON_BODY_BYTES) throw BodyTooLargeException("JSON body exceeds 64 KB")
        val json = JSONObject(String(req.body, StandardCharsets.UTF_8))
        val watchPkg = json.optString("watchPackage", "").trim()
        if (watchPkg.isEmpty()) {
            writeJson(out, 400, errorJson("watchPackage is required"))
            return
        }
        val payloadBytes = when {
            json.has("dataBase64") && !json.isNull("dataBase64") ->
                Base64.decode(json.getString("dataBase64"), Base64.DEFAULT)
            json.has("data") && !json.isNull("data") -> {
                val raw = json.get("data")
                raw.toString().toByteArray(StandardCharsets.UTF_8)
            }
            else -> ByteArray(0)
        }
        val latch = CountDownLatch(1)
        var ok = false
        var code = -1
        var msg = "Timed out waiting for watch ACK"
        delegate.sendP2PMessage(
            watchPackage = watchPkg,
            watchFingerprint = json.optString("watchFingerprint", "").ifBlank { null },
            phonePackage = json.optString("phonePackage", "").ifBlank { null },
            phoneFingerprint = json.optString("phoneFingerprint", "").ifBlank { null },
            payload = payloadBytes,
            requestId = json.optString("requestId", "").ifBlank { null },
        ) { success, statusCode, message ->
            ok = success
            code = statusCode
            msg = message
            latch.countDown()
        }
        latch.await(16, TimeUnit.SECONDS)
        val resp = JSONObject().apply {
            put("ok", ok)
            put("statusCode", code)
            put("message", msg)
        }
        writeJson(out, if (ok) 200 else 502, resp.toString())
    }

    private fun handleP2PPing(req: HttpReq, delegate: HuaweiLocalBridgeDelegate, out: OutputStream) {
        if (req.body.size > MAX_JSON_BODY_BYTES) throw BodyTooLargeException("JSON body exceeds 64 KB")
        val json = JSONObject(String(req.body, StandardCharsets.UTF_8))
        val watchPkg = json.optString("watchPackage", "").trim()
        if (watchPkg.isEmpty()) {
            writeJson(out, 400, errorJson("watchPackage is required"))
            return
        }
        val latch = CountDownLatch(1)
        var ok = false
        var code = -1
        var msg = "Timed out waiting for watch pong"
        delegate.pingP2PApp(
            watchPackage = watchPkg,
            phonePackage = json.optString("phonePackage", "").ifBlank { null },
            requestId = json.optString("requestId", "").ifBlank { null },
        ) { success, statusCode, message ->
            ok = success
            code = statusCode
            msg = message
            latch.countDown()
        }
        latch.await(12, TimeUnit.SECONDS)
        val resp = JSONObject().apply {
            put("ok", ok)
            put("statusCode", code)
            put("message", msg)
        }
        writeJson(out, if (ok) 200 else 502, resp.toString())
    }

    private fun handleP2PFile(req: HttpReq, delegate: HuaweiLocalBridgeDelegate, out: OutputStream) {
        if (req.body.size > MAX_FILE_JSON_BODY_BYTES) throw BodyTooLargeException("File JSON exceeds limit")
        val json = JSONObject(String(req.body, StandardCharsets.UTF_8))
        val watchPkg = json.optString("watchPackage", "").trim()
        val fileName = json.optString("fileName", "").trim()
        val b64 = json.optString("dataBase64", "")
        if (watchPkg.isEmpty() || fileName.isEmpty() || b64.isEmpty()) {
            writeJson(out, 400, errorJson("watchPackage, fileName and dataBase64 are required"))
            return
        }
        val data = Base64.decode(b64, Base64.DEFAULT)
        if (data.size > MAX_FILE_DECODED_BYTES) throw BodyTooLargeException("Decoded file exceeds 4 MB")
        val latch = CountDownLatch(1)
        var ok = false
        var code = -1
        var msg = "File upload started"
        delegate.sendP2PFile(
            watchPackage = watchPkg,
            watchFingerprint = json.optString("watchFingerprint", "").ifBlank { null },
            phonePackage = json.optString("phonePackage", "").ifBlank { null },
            phoneFingerprint = json.optString("phoneFingerprint", "").ifBlank { null },
            fileName = fileName,
            data = data,
            requestId = json.optString("requestId", "").ifBlank { null },
        ) { success, statusCode, message ->
            ok = success
            code = statusCode
            msg = message
            latch.countDown()
        }
        latch.await(30, TimeUnit.SECONDS)
        val resp = JSONObject().apply {
            put("ok", ok)
            put("statusCode", code)
            put("message", msg)
        }
        writeJson(out, if (ok) 200 else 502, resp.toString())
    }

    private fun handleInstallApp(req: HttpReq, delegate: HuaweiLocalBridgeDelegate, out: OutputStream) {
        if (req.body.isEmpty()) {
            writeJson(out, 400, errorJson("Empty .bin request body"))
            return
        }
        if (req.body.size > MAX_BIN_BODY_BYTES) throw BodyTooLargeException(".bin exceeds 8 MB limit")
        val method = req.query["method"]?.lowercase(Locale.ROOT) ?: "standard"
        val latch = CountDownLatch(1)
        var ok = false
        var code = -1
        var msg = "Install queued"
        delegate.installBinApp(req.body, method) { success, statusCode, message ->
            ok = success
            code = statusCode
            msg = message
            latch.countDown()
        }
        latch.await(15, TimeUnit.SECONDS)
        val resp = JSONObject().apply {
            put("ok", ok)
            put("statusCode", code)
            put("message", msg)
        }
        writeJson(out, if (ok) 202 else 400, resp.toString())
    }

    private fun isAuthorized(
        headers: Map<String, String>,
        query: Map<String, String>,
        expected: ByteArray,
    ): Boolean {
        if (expected.isEmpty()) return false
        val authHeader = headers["authorization"]
        val candidate = when {
            authHeader != null && authHeader.startsWith("Bearer ", ignoreCase = true) ->
                authHeader.substring(7).trim()
            query.containsKey("token") -> query["token"]?.trim().orEmpty()
            else -> ""
        }
        if (candidate.isEmpty()) return false
        return MessageDigest.isEqual(expected, candidate.toByteArray(StandardCharsets.UTF_8))
    }

    private class BodyTooLargeException(message: String) : IOException(message)

    private class HttpReq(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun readHttpRequest(input: InputStream): HttpReq? {
        val headerBuf = ByteArrayOutputStream()
        var matched = 0
        while (headerBuf.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBuf.write(b)
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        if (matched != 4) return null
        val headerText = String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        if (lines.isEmpty()) return null
        val parts = lines[0].split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase(Locale.ROOT)
        val rawTarget = parts[1]
        val qIdx = rawTarget.indexOf('?')
        val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
        val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()
        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength < 0 || contentLength > MAX_BIN_BODY_BYTES) {
            throw BodyTooLargeException("Content-Length exceeds allowed limit")
        }
        val body = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
        return HttpReq(method, path, query, headers, body)
    }

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read == -1) throw IOException("Unexpected EOF reading request body")
            offset += read
        }
        return out
    }

    private fun parseQuery(raw: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val k = URLDecoder.decode(if (eq >= 0) pair.substring(0, eq) else pair, "UTF-8")
            val v = if (eq >= 0) URLDecoder.decode(pair.substring(eq + 1), "UTF-8") else ""
            map[k] = v
        }
        return map
    }

    private fun writeJson(out: OutputStream, status: Int, body: String) {
        val reason = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            502 -> "Bad Gateway"
            503 -> "Service Unavailable"
            else -> "Error"
        }
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = ("HTTP/1.1 $status $reason\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n").toByteArray(StandardCharsets.UTF_8)
        out.write(headers)
        out.write(bytes)
        out.flush()
    }

    private fun errorJson(message: String): String =
        JSONObject().apply {
            put("ok", false)
            put("error", message)
        }.toString()
}
