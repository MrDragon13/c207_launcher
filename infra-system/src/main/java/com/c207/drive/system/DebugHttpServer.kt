package com.c207.drive.system

import com.c207.drive.domain.debug.DebugEndpoint
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DebugHttpServer(
    private val port: Int = DEFAULT_PORT,
    private val bindHost: String = BIND_HOST,
    private val snapshot: () -> String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DebugEndpoint {
    companion object {
        const val DEFAULT_PORT: Int = 8765
        const val BIND_HOST: String = "127.0.0.1"
    }
    private val lock = Any()
    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var actualPort: Int = -1
    @Volatile private var scope: CoroutineScope = newScope()
    private val activeClients = ConcurrentHashMap.newKeySet<Socket>()

    override fun start() {
        val socket: ServerSocket
        val acceptScope: CoroutineScope
        synchronized(lock) {
            if (running.get()) return
            if (!scope.isActive) {
                scope = newScope()
            }
            socket = ServerSocket(port, 8, InetAddress.getByName(bindHost))
            socket.soTimeout = 1000
            serverSocket = socket
            actualPort = socket.localPort
            acceptScope = scope
            running.set(true)
        }
        try {
            acceptScope.launch {
                acceptLoop(socket)
            }
        } catch (t: Throwable) {
            // Bind succeeded but launching accept loop failed: do not leave half-running server.
            synchronized(lock) {
                if (serverSocket === socket) {
                    running.set(false)
                    serverSocket = null
                    actualPort = -1
                }
            }
            closeQuietly(socket)
            throw t
        }
    }

    override fun stop() {
        val socket: ServerSocket?
        val scopeToCancel: CoroutineScope?
        synchronized(lock) {
            running.set(false)
            socket = serverSocket
            scopeToCancel = scope
            serverSocket = null
            actualPort = -1
        }
        closeQuietly(socket)
        val clientsToClose = activeClients.toList()
        activeClients.clear()
        clientsToClose.forEach { closeQuietly(it) }
        scopeToCancel?.cancel()
    }

    override fun isRunning(): Boolean = running.get()

    fun listeningPort(): Int = actualPort

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get() && !socket.isClosed) {
            try {
                val client = socket.accept()
                if (!running.get()) {
                    closeQuietly(client)
                    break
                }
                activeClients.add(client)
                scope.launch {
                    try {
                        handleClient(client)
                    } catch (_: Exception) {
                        closeQuietly(client)
                    } finally {
                        activeClients.remove(client)
                    }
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

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private fun closeQuietly(socket: ServerSocket?) {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }
}
