package com.openflow.llm

import com.openflow.dictation.Polisher
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

sealed class PolishException(message: String) : Exception(message) {
    class InsecureAddress : PolishException("the address must start with https://")
    class Unauthorized : PolishException("the provider rejected the API key")
    class RateLimited : PolishException("the provider is rate limiting requests")
    class Server(code: Int) : PolishException("the provider returned HTTP $code")
    class BadResponse : PolishException("the provider sent an unusable reply")
    class Offline : PolishException("could not reach the provider")
    class Timeout : PolishException("the provider took too long")
}

/**
 * Sends cleaned transcript text to an OpenAI-compatible `chat/completions` endpoint (P6: only
 * the prompt, the text and the model settings). Any failure is a typed result so the caller
 * inserts the rule-cleaned text instead (R7).
 */
class OpenAiPolisher(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val tone: Prompt.Tone = Prompt.Tone.LIGHT,
    private val timeoutMillis: Long = 4_000,
    /** Tests talk to a local server over plain HTTP; the app never sets this. */
    private val allowInsecure: Boolean = false,
) : Polisher {

    @Volatile
    private var connection: HttpURLConnection? = null
    @Volatile
    private var task: FutureTask<String>? = null

    override fun polish(text: String): Result<String> {
        if (!allowInsecure && !isSecure(baseUrl)) return Result.failure(PolishException.InsecureAddress())
        // A task gives one overall deadline; socket timeouts alone only bound each read.
        val request = FutureTask { call(text) }
        task = request
        Thread(request, "openflow-polish").apply { isDaemon = true }.start()
        return try {
            Result.success(request.get(timeoutMillis, TimeUnit.MILLISECONDS))
        } catch (e: TimeoutException) {
            cancel()
            Result.failure(PolishException.Timeout())
        } catch (e: ExecutionException) {
            Result.failure(e.cause as? PolishException ?: PolishException.BadResponse())
        } catch (e: java.util.concurrent.CancellationException) {
            Result.failure(PolishException.Timeout())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            cancel()
            Result.failure(PolishException.Timeout())
        } finally {
            task = null
        }
    }

    override fun cancel() {
        task?.cancel(true)
        connection?.disconnect()
    }

    private fun call(text: String): String {
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", Prompt.system(tone)))
                    .put(JSONObject().put("role", "user").put("content", Prompt.user(text))),
            )
            .toString()
        try {
            val http = URL(baseUrl.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection
            connection = http
            try {
                http.connectTimeout = timeoutMillis.toInt()
                http.readTimeout = timeoutMillis.toInt()
                // A redirect could move the text and key to a host the user never agreed to.
                http.instanceFollowRedirects = false
                http.requestMethod = "POST"
                http.doOutput = true
                http.setRequestProperty("Content-Type", "application/json")
                if (apiKey.isNotEmpty()) http.setRequestProperty("Authorization", "Bearer $apiKey")
                http.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                when (val code = http.responseCode) {
                    200 -> Unit
                    401, 403 -> throw PolishException.Unauthorized()
                    429 -> throw PolishException.RateLimited()
                    else -> throw PolishException.Server(code)
                }
                val reply = http.inputStream.use { it.readNBytesCompat(MAX_REPLY_BYTES) }
                return accept(text, parse(String(reply, Charsets.UTF_8)))
            } finally {
                http.disconnect()
                connection = null
            }
        } catch (e: SocketTimeoutException) {
            throw PolishException.Timeout()
        } catch (e: IOException) {
            throw PolishException.Offline()
        }
    }

    private fun parse(reply: String): String = try {
        JSONObject(reply).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    } catch (e: JSONException) {
        throw PolishException.BadResponse()
    }

    /** L4: reject empty output and output far longer than the input. */
    private fun accept(input: String, output: String): String {
        val cleaned = output.trim().removePrefix("<transcript>").removeSuffix("</transcript>").trim()
        if (cleaned.isEmpty() || cleaned.length > input.length * 2 + 80) throw PolishException.BadResponse()
        return cleaned
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() <= limit) {
            val read = read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
        }
        throw PolishException.BadResponse()
    }

    companion object {
        private const val MAX_REPLY_BYTES = 256 * 1024

        fun isSecure(url: String): Boolean =
            url.startsWith("https://", ignoreCase = true) && url.length > "https://".length
    }
}
