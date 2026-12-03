package com.esheep.callflash

import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Minimal HTTP/1.1 client bound strictly to a caller-provided WiFi [Network]
 * and restricted to private/link-local IPv4 addresses.
 * Never uses the default process network (so traffic never leaves over cellular)
 * and never logs request bodies.
 */
object LocalHttpClient {

    data class Response(val code: Int, val body: String)

    private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun get(
        network: Network,
        hostIp: String,
        port: Int,
        path: String,
        timeoutMs: Int,
    ): Response = request(network, "GET", hostIp, port, path, null, timeoutMs)

    fun postJson(
        network: Network,
        hostIp: String,
        port: Int,
        path: String,
        jsonBody: String,
        timeoutMs: Int,
    ): Response = request(network, "POST", hostIp, port, path, jsonBody, timeoutMs)

    private fun request(
        network: Network,
        method: String,
        hostIp: String,
        port: Int,
        path: String,
        jsonBody: String?,
        timeoutMs: Int,
    ): Response {
        val addr = validateLocalIpv4(hostIp)
        val socket = Socket()
        try {
            network.bindSocket(socket)
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(addr, port), timeoutMs)

            val bodyBytes = jsonBody?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
            val header = buildString {
                append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostIp).append(':').append(port).append("\r\n")
                append("Connection: close\r\n")
                if (jsonBody != null) {
                    append("Content-Type: application/json\r\n")
                }
                append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("\r\n")
            }.toByteArray(StandardCharsets.US_ASCII)

            val out = socket.getOutputStream()
            out.write(header)
            if (bodyBytes.isNotEmpty()) {
                out.write(bodyBytes)
            }
            out.flush()

            return readResponse(socket.getInputStream())
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun validateLocalIpv4(hostIp: String): Inet4Address {
        if (!IPV4_REGEX.matches(hostIp)) {
            throw IllegalArgumentException("Non-IPv4 host rejected: $hostIp")
        }
        val addr = InetAddress.getByName(hostIp)
        if (addr !is Inet4Address || (!addr.isSiteLocalAddress && !addr.isLinkLocalAddress)) {
            throw IllegalArgumentException("Non-LAN IPv4 rejected: $hostIp")
        }
        return addr
    }

    private fun readResponse(input: InputStream): Response {
        val raw = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        var headerEnd = -1
        var contentLength = -1

        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            raw.write(buf, 0, n)
            val bytes = raw.toByteArray()
            if (headerEnd < 0) {
                headerEnd = findHeaderEnd(bytes)
                if (headerEnd >= 0) {
                    val headerText = String(bytes, 0, headerEnd, StandardCharsets.US_ASCII)
                    contentLength = parseContentLength(headerText)
                }
            }
            if (headerEnd >= 0 && contentLength >= 0 && bytes.size >= headerEnd + contentLength) {
                break
            }
            if (bytes.size > 64 * 1024) break
        }

        val all = raw.toByteArray()
        if (headerEnd < 0) {
            throw IllegalStateException("Malformed HTTP response")
        }
        val headerText = String(all, 0, headerEnd, StandardCharsets.US_ASCII)
        val statusLine = headerText.lineSequence().firstOrNull().orEmpty()
        val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw IllegalStateException("Missing HTTP status code")
        val bodyLen = if (contentLength >= 0) {
            minOf(contentLength, all.size - headerEnd)
        } else {
            all.size - headerEnd
        }
        val body = String(all, headerEnd, maxOf(0, bodyLen), StandardCharsets.UTF_8)
        return Response(code, body)
    }

    private fun findHeaderEnd(bytes: ByteArray): Int {
        for (i in 0..bytes.size - 4) {
            if (bytes[i] == '\r'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte() &&
                bytes[i + 2] == '\r'.code.toByte() &&
                bytes[i + 3] == '\n'.code.toByte()
            ) {
                return i + 4
            }
        }
        return -1
    }

    private fun parseContentLength(headerText: String): Int {
        for (line in headerText.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals("Content-Length", ignoreCase = true)) {
                return line.substring(idx + 1).trim().toIntOrNull() ?: -1
            }
        }
        return -1
    }
}
