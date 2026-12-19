package com.jarves.mh.codebridge.preview

import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class WebPreviewInfo(
    val projectId: String,
    val root: File,
    val port: Int,
    val host: String = "127.0.0.1",
) {
    val url: String
        get() = if (host.contains(':')) "http://[$host]:$port/" else "http://$host:$port/"
}

object WebPreviewDetector {
    /** Returns the static root to serve, or null when this is not a web project. */
    fun detect(projectRoot: File): File? {
        val root = projectRoot.canonicalFile
        if (!root.isDirectory) return null
        if (File(root, "index.html").isFile) return root
        val hasPackage = File(root, "package.json").isFile
        val candidates = listOf("dist", "build", "public", "out")
        candidates.firstOrNull { File(root, "$it/index.html").isFile }
            ?.let { return File(root, it).canonicalFile }
        // A package.json project without a built/static entry still gets the
        // button; the server explains that index.html is missing instead of
        // making the user remember build/serve commands.
        return if (hasPackage) root else null
    }
}

/**
 * Tiny localhost-only static server for CodeBridge web previews.
 * It never binds to the LAN and refuses paths outside the project root.
 */
class WebPreviewServer private constructor(
    val info: WebPreviewInfo,
    private val serverSocket: ServerSocket,
) {
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "codebridge-web-preview").apply { isDaemon = true }
    }
    private val acceptThread = Thread({ acceptLoop() }, "codebridge-web-preview-accept").apply {
        isDaemon = true
        start()
    }

    val isRunning: Boolean get() = running.get() && !serverSocket.isClosed

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket.close() }
        executor.shutdownNow()
        acceptThread.interrupt()
    }

    private fun acceptLoop() {
        while (running.get()) {
            val socket = try {
                serverSocket.accept()
            } catch (_: Throwable) {
                break
            }
            executor.execute { runCatching { handle(socket) } }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val input = BufferedInputStream(client.getInputStream())
            val requestLine = readLine(input) ?: return
            // Drain headers (bounded).
            var headerBytes = 0
            while (true) {
                val line = readLine(input) ?: break
                headerBytes += line.length
                if (line.isEmpty() || headerBytes > 32_768) break
            }
            val parts = requestLine.split(' ')
            if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) {
                respond(client, 405, "text/plain; charset=utf-8", "Method not allowed".toByteArray(), headOnly = false)
                return
            }
            val headOnly = parts[0] == "HEAD"
            val rawPath = parts[1].substringBefore('?').substringBefore('#')
            val decoded = runCatching {
                URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
            }.getOrDefault("/")
            val relative = decoded.trimStart('/').ifBlank { "index.html" }
            var target = File(info.root, relative).canonicalFile
            if (!target.toPath().startsWith(info.root.toPath())) {
                respond(client, 403, "text/plain; charset=utf-8", "Forbidden".toByteArray(), headOnly)
                return
            }
            if (target.isDirectory) target = File(target, "index.html").canonicalFile
            if (!target.isFile) {
                // SPA-style fallback for extensionless routes.
                val fallback = File(info.root, "index.html")
                if (!relative.contains('.') && fallback.isFile) {
                    target = fallback
                } else {
                    val body = if (relative == "index.html") {
                        "index.html not found. Build the web project first, or create index.html."
                    } else {
                        "Not found: /$relative"
                    }
                    respond(client, 404, "text/plain; charset=utf-8", body.toByteArray(), headOnly)
                    return
                }
            }
            respond(client, 200, mimeType(target), target.readBytes(), headOnly)
        }
    }

    private fun respond(socket: Socket, status: Int, contentType: String, body: ByteArray, headOnly: Boolean) {
        val reason = when (status) {
            200 -> "OK"; 403 -> "Forbidden"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; else -> "Error"
        }
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly) out.write(body)
        out.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = mutableListOf<Byte>()
        while (bytes.size <= 8_192) {
            val next = input.read()
            if (next == -1) return if (bytes.isEmpty()) null else String(bytes.toByteArray(), StandardCharsets.ISO_8859_1).trimEnd('\r')
            if (next == '\n'.code) {
                return String(bytes.toByteArray(), StandardCharsets.ISO_8859_1).trimEnd('\r')
            }
            bytes += next.toByte()
        }
        return String(bytes.toByteArray(), StandardCharsets.ISO_8859_1)
    }

    private fun mimeType(file: File): String = when (file.extension.lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "json", "map" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "txt", "md" -> "text/plain; charset=utf-8"
        "wasm" -> "application/wasm"
        else -> "application/octet-stream"
    }

    companion object {
        fun start(projectId: String, root: File, preferredPort: Int = 8000): WebPreviewServer {
            val canonicalRoot = root.canonicalFile
            require(canonicalRoot.isDirectory) { "Web preview folder does not exist." }
            // Prefer the platform loopback (IPv6 ::1 where the runtime
            // prefers it, otherwise 127.0.0.1); never bind to the LAN.
            val loopbacks = listOfNotNull(
                runCatching { InetAddress.getLoopbackAddress() }.getOrNull(),
                runCatching { InetAddress.getByName("::1") }.getOrNull(),
                runCatching { InetAddress.getByName("127.0.0.1") }.getOrNull(),
            ).distinctBy { it.hostAddress }
            var lastError: Throwable? = null
            for (port in preferredPort..preferredPort + 20) {
                for (loopback in loopbacks) {
                    try {
                        val socket = ServerSocket(port, 50, loopback)
                        return WebPreviewServer(
                            WebPreviewInfo(projectId, canonicalRoot, socket.localPort, loopback.hostAddress ?: "127.0.0.1"),
                            socket,
                        )
                    } catch (error: Throwable) {
                        lastError = error
                    }
                }
            }
            // Last resort: any free ephemeral port.
            for (loopback in loopbacks) {
                try {
                    val socket = ServerSocket(0, 50, loopback)
                    return WebPreviewServer(
                        WebPreviewInfo(projectId, canonicalRoot, socket.localPort, loopback.hostAddress ?: "127.0.0.1"),
                        socket,
                    )
                } catch (error: Throwable) {
                    lastError = error
                }
            }
            throw IllegalStateException(
                "Could not start web preview server: ${lastError?.message}",
                lastError,
            )
        }
    }
}

/** One preview at a time; switching projects stops the previous server. */
object WebPreviewManager {
    private var server: WebPreviewServer? = null

    @Synchronized
    fun current(projectId: String): WebPreviewInfo? =
        server?.takeIf { it.isRunning && it.info.projectId == projectId }?.info

    @Synchronized
    fun start(projectId: String, root: File): WebPreviewInfo {
        val existing = server
        if (existing != null && existing.isRunning &&
            existing.info.projectId == projectId &&
            existing.info.root == root.canonicalFile
        ) {
            return existing.info
        }
        existing?.stop()
        val started = WebPreviewServer.start(projectId, root)
        server = started
        return started.info
    }

    @Synchronized
    fun stop(projectId: String? = null) {
        val existing = server ?: return
        if (projectId == null || existing.info.projectId == projectId) {
            existing.stop()
            server = null
        }
    }
}
