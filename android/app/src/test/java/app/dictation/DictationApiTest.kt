package app.dictation

import java.io.DataInputStream
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationApiTest {
    @Test
    fun aRejectedTokenOrARateLimitKeepsTheRecording() {
        for (code in listOf(401, 403, 429)) {
            assertEquals(DictateResult.Retryable("$code no", tryAnother = false), DictationApi.failure(code, "$code no"))
        }
    }

    @Test
    fun audioTheServerRefusesIsKeptToo() {
        for (code in listOf(400, 404, 413, 415)) {
            assertEquals(DictateResult.Retryable("$code no", tryAnother = true), DictationApi.failure(code, "$code no"))
        }
    }

    @Test
    fun anUploadThatTookTooLongIsKept() {
        assertEquals(DictateResult.Retryable("408 no", tryAnother = false, noSignal = true), DictationApi.failure(408, "408 no"))
    }

    @Test
    fun aServerErrorKeepsTheRecordingAndTriesTheOthers() {
        for (code in listOf(500, 502, 503)) {
            assertEquals(DictateResult.Retryable("$code no", tryAnother = true), DictationApi.failure(code, "$code no"))
        }
    }

    private val wav = Upload.wav(ByteArray(32_000))
    private var firstLine = ""

    /** Answers one request with [code] and [body], on this computer. Waits [pauseMs] after each megabyte it reads. */
    private fun <T> server(code: Int, body: String, pauseMs: Long = 0, test: (String) -> T): T =
        ServerSocket(0).use { listening ->
            thread(isDaemon = true) {
                listening.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream().buffered())
                    var left = 0
                    @Suppress("DEPRECATION")
                    firstLine = input.readLine()
                    while (true) {
                        @Suppress("DEPRECATION") val header = input.readLine()
                        if (header.isEmpty()) break
                        if (header.startsWith("Content-Length: ")) left = header.substringAfter(": ").toInt()
                    }
                    while (left > 0) {
                        val part = minOf(left, 1_000_000)
                        input.readFully(ByteArray(part))
                        left -= part
                        Thread.sleep(pauseMs)
                    }
                    val answer = "HTTP/1.1 $code x\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                    socket.getOutputStream().write(answer.toByteArray())
                }
            }
            test("http://127.0.0.1:${listening.localPort}")
        }

    @Test
    fun aTextComesBack() {
        val answer = """{"text": "Hello.", "empty": false, "cleaned": true, "ms": {"asr": 5, "cleanup": 6}}"""
        assertEquals(
            DictateResult.Ok("Hello.", empty = false, cleaned = true, asrMs = 5, cleanupMs = 6),
            server(200, answer) { DictationApi.send(it, "t", wav) },
        )
    }

    @Test
    fun anAnswerWithoutATextKeepsTheRecording() {
        for (answer in listOf("{}", """{"text": "", "empty": false}""", "<html>Sign in to the Wi-Fi</html>")) {
            val result = server(200, answer) { DictationApi.send(it, "t", wav) }
            assertTrue("$answer gave $result", result is DictateResult.Retryable)
        }
    }

    @Test
    fun withNobodyThereItIsNoSignal() {
        val port = ServerSocket(0).use { it.localPort }
        val result = DictationApi.send("http://127.0.0.1:$port", "t", wav)
        assertTrue("$result", result is DictateResult.Retryable && result.noSignal && !result.tryAnother)
    }

    @Test(timeout = 20_000)
    fun anUploadThatStopsHalfwayIsGivenUp() {
        ServerSocket(0).use { deaf -> // Accepts the connection and then never reads.
            val big = Upload.wav(ByteArray(50_000_000))
            val result = DictationApi.send("http://127.0.0.1:${deaf.localPort}", "t", big, stallMs = 500)
            assertTrue("$result", result is DictateResult.Retryable && result.noSignal)
        }
    }

    @Test
    fun aSlowUploadThatKeepsMovingIsNotGivenUp() {
        val big = Upload.wav(ByteArray(50_000_000)) // About 2 s, four times the limit.
        val result = server(200, """{"text": "Hello.", "empty": false}""", pauseMs = 40) {
            DictationApi.send(it, "t", big, stallMs = 500)
        }
        assertTrue("$result", result is DictateResult.Ok)
    }

    @Test
    fun theStyleIsInTheAddress() {
        val answer = """{"text":"hi","empty":false}"""
        for ((style, path) in listOf(
            Style.NORMAL to "/v1/dictate",
            Style.SHORT to "/v1/dictate?style=short",
            Style.VERY_SHORT to "/v1/dictate?style=very_short",
        )) {
            server(200, answer) { DictationApi.send(it, "t", Upload.wav(ByteArray(32_000), style)) }
            assertEquals("POST $path HTTP/1.1", firstLine)
        }
    }
}
