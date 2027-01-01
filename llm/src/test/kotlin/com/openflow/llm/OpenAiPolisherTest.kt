package com.openflow.llm

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenAiPolisherTest {

    private var server: HttpServer? = null
    private var requestBody = ""

    private fun serve(status: Int, body: String, delayMillis: Long = 0): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/chat/completions") { exchange ->
            requestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            Thread.sleep(delayMillis)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @AfterEach
    fun stop() {
        server?.stop(0)
    }

    private fun reply(content: String) = JSONObject()
        .put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("content", content))))
        .toString()

    private fun polisher(url: String, timeout: Long = 4_000) =
        OpenAiPolisher(url, "k", "m", timeoutMillis = timeout, allowInsecure = true)

    private fun failure(status: Int, body: String) =
        polisher(serve(status, body)).polish("hello there").exceptionOrNull()

    @Test
    fun successReturnsTextAndSendsOnlyPromptTextAndModel() {
        val result = polisher(serve(200, reply("Hello there."))).polish("hello there")
        assertEquals("Hello there.", result.getOrThrow())
        assertEquals(setOf("model", "temperature", "messages"), JSONObject(requestBody).keys().asSequence().toSet())
    }

    @Test
    fun errorsAreTyped() {
        assertTrue(failure(401, "") is PolishException.Unauthorized)
        stop()
        assertTrue(failure(429, "") is PolishException.RateLimited)
        stop()
        assertTrue(failure(500, "") is PolishException.Server)
        stop()
        assertTrue(failure(200, "{broken") is PolishException.BadResponse)
        stop()
        assertTrue(failure(200, reply("")) is PolishException.BadResponse)
        stop()
        assertTrue(failure(200, reply("x".repeat(500))) is PolishException.BadResponse)
    }

    @Test
    fun slowReplyTimesOut() {
        val result = polisher(serve(200, reply("ok"), delayMillis = 1_000), timeout = 200).polish("hi")
        assertTrue(result.exceptionOrNull() is PolishException.Timeout)
    }

    @Test
    fun unreachableServerIsOffline() {
        val result = polisher("http://127.0.0.1:1").polish("hi")
        assertTrue(result.exceptionOrNull() is PolishException.Offline)
    }

    @Test
    fun plainHttpIsRefused() {
        val result = OpenAiPolisher("http://example.invalid", "k", "m").polish("hi")
        assertTrue(result.exceptionOrNull() is PolishException.InsecureAddress)
    }
}
