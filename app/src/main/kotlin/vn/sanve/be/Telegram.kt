package vn.sanve.be

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONException
import org.json.JSONObject

/** The message is safe to show and log: it never contains the request URL, which holds the bot token. */
class TelegramException(message: String, val temporary: Boolean = false) : Exception(message)

class Telegram(
    private val token: String,
    private val baseUrl: String = "https://api.telegram.org",
    private val pause: (Long) -> Unit = Thread::sleep,
) {

    fun sendMessage(chatId: String, text: String) {
        repeat(MAX_SENDS - 1) {
            try {
                send(chatId, text)
                return
            } catch (e: TelegramException) {
                if (!e.temporary) throw e
                pause(RETRY_DELAY_MS)
            }
        }
        send(chatId, text)
    }

    private fun send(chatId: String, text: String) {
        if (!TOKEN.matches(token)) throw TelegramException("Bot token không đúng dạng")
        // The original exception is dropped on purpose: its text can contain the URL.
        val (status, body) = try {
            post(URL("$baseUrl/bot$token/sendMessage"), mapOf("chat_id" to chatId, "text" to text))
        } catch (_: IOException) {
            throw TelegramException("Không kết nối được Telegram", temporary = true)
        }
        val json = try {
            JSONObject(body)
        } catch (_: JSONException) {
            JSONObject()
        }
        if (!json.optBoolean("ok")) {
            throw TelegramException(
                "Telegram báo lỗi HTTP $status ${json.optString("description")}".trim(),
                temporary = status == 429 || status >= 500,
            )
        }
    }

    private fun post(url: URL, form: Map<String, String>): Pair<Int, String> {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
        const val MAX_SENDS = 3
        const val RETRY_DELAY_MS = 3_000L
        val TOKEN = Regex("""\d+:[\w-]{30,}""")
    }
}
