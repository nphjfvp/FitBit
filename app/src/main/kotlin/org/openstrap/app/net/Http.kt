package org.openstrap.app.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The plain HTTP setup the app's few network calls share: one way to open a connection and one capped read. */
object Http {
    /** How long to wait for a connection, the same for every call. */
    const val CONNECT_MS = 15_000

    /** The most a text reply may hold. Real replies are a few kilobytes. */
    const val MAX_TEXT_BYTES = 4 * 1024 * 1024

    private const val BUFFER = 16 * 1024

    /** The status codes of a reply that worked. */
    private val OK = 200..299

    /** A connection to [url] with the connect timeout, [readMs] and [headers] set. The caller must disconnect it. */
    fun open(url: String, readMs: Int, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_MS
        conn.readTimeout = readMs
        headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
        return conn
    }

    /** The text of the reply on [conn]: its body when the status is 2xx, else its error body, empty when there is none. */
    fun replyText(conn: HttpURLConnection, code: Int, maxBytes: Int = MAX_TEXT_BYTES): String =
        (if (code in OK) conn.inputStream else conn.errorStream)?.use { readText(it, maxBytes) }.orEmpty()

    /** All of [input] as UTF-8 text. Throws [IOException] when it holds more than [maxBytes]. */
    fun readText(input: InputStream, maxBytes: Int = MAX_TEXT_BYTES): String =
        String(readBytes(input, maxBytes, "reply"), Charsets.UTF_8)

    /** All of [input] as bytes. Throws [IOException] saying [what] is too large when it holds more than [maxBytes]. */
    fun readBytes(input: InputStream, maxBytes: Int, what: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > maxBytes) throw IOException("$what too large")
        }
        return out.toByteArray()
    }
}
