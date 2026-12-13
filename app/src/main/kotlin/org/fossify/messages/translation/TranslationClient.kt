package org.fossify.messages.translation

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The translation server answered, but not with a translation. */
class TranslationException(message: String) : IOException(message)

/**
 * Talks to the translation server. The request carries a template and a sender, both made
 * by [MessageMasker], and the target language. Nothing else: no device id, nothing about
 * the owner of the phone.
 */
object TranslationClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 45_000
    private const val HTTP_OK = 200

    /** Blocks until the server answers, so call it from a background thread. */
    @Throws(IOException::class)
    fun translate(
        serverUrl: String,
        token: String,
        template: String,
        target: String,
        sender: String,
    ): String {
        val url = URL(serverUrl.trim().trimEnd('/') + "/v1/translate")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Authorization", "Bearer ${token.trim()}")

            val request = JSONObject()
                .put("template", template)
                .put("target", target)
                .put("sender", sender)
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code == HTTP_OK) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code != HTTP_OK) {
                throw TranslationException(errorDetail(body) ?: "HTTP $code")
            }

            return try {
                JSONObject(body).getString("translation")
            } catch (e: JSONException) {
                throw TranslationException("unexpected answer from the server")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** The server explains errors as {"detail": "..."}; anything else is not worth showing. */
    private fun errorDetail(body: String): String? {
        return try {
            JSONObject(body).optString("detail").takeIf { it.isNotBlank() && !it.startsWith("[") }
        } catch (e: JSONException) {
            null
        }
    }
}
