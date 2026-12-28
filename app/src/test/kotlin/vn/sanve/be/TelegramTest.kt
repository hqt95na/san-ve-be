package vn.sanve.be

import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramTest {
    private val token = "123:" + "x".repeat(35)
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val telegram = Telegram(token, "http://127.0.0.1:${server.localPort}", pause = { pauses++ })
    private var pauses = 0
    private var requestLine = ""
    private var requestBody = ""

    @After
    fun close() = server.close()

    /** Answers one request per response, in order. */
    private fun respond(vararg responses: Pair<String, String>) {
        thread(isDaemon = true) { responses.forEach { (status, body) -> answer(status, body) } }
    }

    private fun respond(status: String, body: String) = respond(status to body)

    private fun answer(status: String, body: String) = server.accept().use { socket ->
        val reader = socket.getInputStream().bufferedReader()
        requestLine = reader.readLine()
        val headers = generateSequence { reader.readLine().ifEmpty { null } }.toList()
        val length = headers.firstNotNullOf { Regex("(?i)content-length: (\\d+)").matchEntire(it) }
            .groupValues[1].toInt()
        requestBody = String(CharArray(length) { reader.read().toChar() })
        val bytes = body.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun assertHidesToken(error: Throwable) =
        assertFalse(token in error.stackTraceToString())

    @Test
    fun `sends chat id and text as a form`() {
        val chatId = "42"
        val text = "Vé rẻ & đẹp\n4.200.000đ"
        respond("200 OK", """{"ok":true,"result":{}}""")

        telegram.sendMessage(chatId, text)

        assertEquals("POST /bot$token/sendMessage HTTP/1.1", requestLine)
        val form = requestBody.split("&").associate {
            it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
        }
        assertEquals(mapOf("chat_id" to chatId, "text" to text), form)
    }

    @Test
    fun `error carries status and description but not the token`() {
        val description = "Bad Request: chat not found"
        respond("400 Bad Request", """{"ok":false,"error_code":400,"description":"$description"}""")

        val error = assertThrows(TelegramException::class.java) { telegram.sendMessage("42", "x") }

        assertTrue("400" in error.message!! && description in error.message!!)
        assertEquals(0, pauses)
        assertHidesToken(error)
    }

    @Test
    fun `non-JSON error page still gives the status`() {
        val response = "502 Bad Gateway" to "<html>"
        respond(response, response, response)

        val error = assertThrows(TelegramException::class.java) { telegram.sendMessage("42", "x") }

        assertTrue("502" in error.message!!)
        assertEquals(2, pauses)
        assertHidesToken(error)
    }

    @Test
    fun `connection failure hides the token`() {
        server.close()

        val error = assertThrows(TelegramException::class.java) { telegram.sendMessage("42", "x") }

        assertEquals(2, pauses)
        assertHidesToken(error)
    }

    @Test
    fun `a send that is rate limited, then fails on the server, succeeds at the third attempt`() {
        respond(
            "429 Too Many Requests" to """{"ok":false,"description":"Too Many Requests"}""",
            "500 Internal Server Error" to "",
            "200 OK" to """{"ok":true,"result":{}}""",
        )

        telegram.sendMessage("42", "x")

        assertEquals(2, pauses)
    }

    @Test
    fun `interrupting the wait stops retrying`() {
        val interrupted = Telegram(token, "http://127.0.0.1:1", pause = { throw InterruptedException() })

        assertThrows(InterruptedException::class.java) { interrupted.sendMessage("42", "x") }
    }

    @Test
    fun `malformed token is rejected without being shown`() {
        val badToken = "bí mật/../"

        val error = assertThrows(TelegramException::class.java) { Telegram(badToken).sendMessage("42", "x") }

        assertFalse(badToken in error.stackTraceToString())
    }
}
