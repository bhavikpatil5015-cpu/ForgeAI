package com.forge.ai

import java.net.ServerSocket
import java.net.InetAddress

internal data class FixtureRequest(val path: String, val headers: Map<String, String>, val body: String)
internal data class FixtureResponse(
    val body: String,
    val contentType: String = "application/json",
    val status: Int = 200,
    val headers: Map<String, String> = emptyMap()
)
internal class LocalHttpFixture(private val handler: (FixtureRequest) -> FixtureResponse) : java.io.Closeable {
    private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort
    private val thread = Thread {
        while (!socket.isClosed) {
            try { socket.accept().use { client ->
                client.soTimeout = 5000
                val reader = client.getInputStream().bufferedReader()
                val request = reader.readLine() ?: return@use
                val headers = mutableMapOf<String, String>()
                while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break; headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim() }
                val count = headers["content-length"]?.toIntOrNull() ?: 0
                val content = CharArray(count); var offset = 0
                while (offset < count) { val read = reader.read(content, offset, count-offset); if (read < 0) break; offset += read }
                val response = handler(FixtureRequest(request.substringAfter(' ').substringBefore(' '), headers, String(content, 0, offset)))
                val body = response.body.toByteArray()
                val extraHeaders = response.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
                client.getOutputStream().use { out -> out.write("HTTP/1.1 ${response.status} OK\r\nContent-Type: ${response.contentType}\r\nContent-Length: ${body.size}\r\nConnection: close\r\n$extraHeaders\r\n".toByteArray()); out.write(body); out.flush() }
            } } catch (e: java.net.SocketException) { if (!socket.isClosed) throw e }
        }
    }.apply { isDaemon = true; start() }
    override fun close() { socket.close(); thread.join(1500) }
}
