package com.c207.drive.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

class DebugHttpServerTest {

    @Test
    fun `serves state and health on loopback and stop closes socket`() {
        val server = DebugHttpServer(
            port = 0,
            bindHost = "127.0.0.1",
            snapshot = { """{"ok":true,"value":42}""" }
        )
        server.start()
        val port = server.listeningPort()
        try {
            assertTrue(server.isRunning())
            assertTrue("ephemeral port should be assigned", port > 0)

            val stateResponse = httpGet(port, "/state")
            assertEquals(200, stateResponse.status)
            assertEquals("""{"ok":true,"value":42}""", stateResponse.body)
            assertTrue(stateResponse.headers["content-type"]?.contains("application/json") == true)

            val healthResponse = httpGet(port, "/health")
            assertEquals(200, healthResponse.status)
            assertTrue(healthResponse.body.contains("ok"))

            val missing = httpGet(port, "/nope")
            assertEquals(404, missing.status)
        } finally {
            server.stop()
        }

        assertFalse(server.isRunning())
        // Stop closes socket: connecting to the previously listening port should fail.
        val connectFailed = runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port), 200)
            }
        }.isFailure
        assertTrue("connection should fail after stop", connectFailed)
    }

    @Test
    fun `stop closes idle connected client promptly`() {
        val server = DebugHttpServer(
            port = 0,
            bindHost = "127.0.0.1",
            snapshot = { """{"ok":true}""" }
        )
        server.start()
        val port = server.listeningPort()
        Socket().use { client ->
            client.soTimeout = 1000
            client.connect(InetSocketAddress("127.0.0.1", port), 1000)
            Thread.sleep(100)
            val stopStart = System.currentTimeMillis()
            server.stop()
            val stopElapsed = System.currentTimeMillis() - stopStart
            assertTrue("stop() took too long: ${stopElapsed}ms", stopElapsed < 500L)
            val readResult = runCatching { client.getInputStream().read() }
            assertTrue("client should receive EOF or socket close", readResult.isFailure || readResult.getOrNull() == -1)
        }
    }

    private data class HttpResponse(val status: Int, val headers: Map<String, String>, val body: String)

    private fun httpGet(port: Int, path: String): HttpResponse {
        Socket().use { socket ->
            socket.soTimeout = 2000
            socket.connect(InetSocketAddress("127.0.0.1", port), 1000)
            socket.getOutputStream().bufferedWriter(Charsets.UTF_8).apply {
                write("GET $path HTTP/1.1\r\n")
                write("Host: 127.0.0.1\r\n")
                write("Connection: close\r\n")
                write("\r\n")
                flush()
            }
            val input = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val statusLine = input.readLine() ?: error("no status line")
            val status = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: error("bad status: $statusLine")
            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val name = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    headers[name] = value
                }
            }
            val body = input.readText()
            return HttpResponse(status, headers, body)
        }
    }
}
