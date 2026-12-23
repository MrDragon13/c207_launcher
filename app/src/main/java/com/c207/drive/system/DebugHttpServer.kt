package com.c207.drive.system

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class DebugHttpServer(
    private val port: Int = 8765,
    private val bindHost: String = "127.0.0.1",
    private val snapshot: () -> String
) {
    private val lock = Any()
    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptExecutor: ExecutorService? = null
    @Volatile private var clientExecutor: ExecutorService? = null
    @Volatile private var actualPort: Int = -1

    fun start() {
        synchronized(lock) {
            if (running.get()) return
            val socket = ServerSocket(port, 8, InetAddress.getByName(bindHost))
            socket.soTimeout = 1000
            serverSocket = socket
            actualPort = socket.localPort
            val accept = Executors.newSingleThreadExecutor { r ->
                Thread(r, "debug-http-accept").apply { isDaemon = true }
            }
            val clients = Executors.newSingleThreadExecutor { r ->
                Thread(r, "debug-http-client").apply { isDaemon = true }
            }
            acceptExecutor = accept
            clientExecutor = clients
            running.set(true)
            accept.execute { acceptLoop(socket, clients) }
        }
    }

    fun stop() {
        val socket: ServerSocket?
        val accept: ExecutorService?
        val clients: ExecutorService?
        synchronized(lock) {
            running.set(false)
            socket = serverSocket
            accept = acceptExecutor
            clients = clientExecutor
            serverSocket = null
            acceptExecutor = null
            clientExecutor = null
            actualPort = -1
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        shutdownExecutor(accept)
        shutdownExecutor(clients)
    }

    fun isRunning(): Boolean = running.get()

    fun listeningPort(): Int = actualPort

    private fun acceptLoop(socket: ServerSocket, clients: ExecutorService) {
        while (running.get() && !socket.isClosed) {
            try {
                val client = socket.accept()
                try {
                    clients.execute { handleClient(client) }
                } catch (_: Exception) {
                    closeQuietly(client)
                }
            } catch (_: SocketTimeoutException) {
                // allow loop to observe running/closed state
            } catch (_: Exception) {
                if (running.get() && !socket.isClosed) {
                    // transient error; keep server alive
                } else {
                    break
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 2000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val path = parts.getOrNull(1).orEmpty()
                // Drain headers (best-effort, bounded).
                var lines = 0
                while (lines < 64) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    lines++
                }
                val response = when {
                    method != "GET" -> httpResponse(405, "text/plain; charset=utf-8", "method not allowed")
                    path == "/state" -> httpResponse(200, "application/json; charset=utf-8", safeSnapshot())
                    path == "/health" -> httpResponse(200, "application/json; charset=utf-8", """{"ok":true}""")
                    else -> httpResponse(404, "text/plain; charset=utf-8", "not found")
                }
                val writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
                writer.write(response)
                writer.flush()
            } catch (_: Exception) {
                // Keep server alive on malformed/broken clients.
            }
        }
    }

    private fun safeSnapshot(): String {
        return try {
            snapshot()
        } catch (_: Exception) {
            """{"error":"snapshot_unavailable"}"""
        }
    }

    private fun httpResponse(status: Int, contentType: String, body: String): String {
        val reason = when (status) {
            200 -> "OK"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Error"
        }
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        return buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append("\r\n")
            append(body)
        }
    }

    private fun shutdownExecutor(executor: ExecutorService?) {
        if (executor == null) return
        try {
            executor.shutdownNow()
            // Do not await on caller thread (may be UI thread). Socket is already closed.
        } catch (_: Exception) {
        }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }
}

