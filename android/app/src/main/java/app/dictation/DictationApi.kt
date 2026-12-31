package app.dictation

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

sealed interface DictateResult {
    /** [asrMs] and [cleanupMs] are the server's own timings, 0 when it does not report them. */
    data class Ok(
        val text: String,
        val empty: Boolean,
        val cleaned: Boolean,
        val asrMs: Int,
        val cleanupMs: Int,
    ) : DictateResult

    /**
     * Any failure. The audio is always kept, to send again later. [tryAnother] is true when the server refused this
     * audio or failed on it (413, 415, 502), so another form of it, or another recording, may still work now. It is
     * false for no network, a timeout, a rate limit, and a missing or rejected token. [noSignal] is true when the
     * server could not be reached, or not for long enough, so trying again is only useful with a better connection.
     */
    data class Retryable(
        val message: String,
        val tryAnother: Boolean,
        val noSignal: Boolean = false,
    ) : DictateResult
}

object DictationApi {
    private const val STALL_MS = 20_000L
    private const val CHUNK = 16 * 1024

    fun dictate(ctx: Context, upload: Upload): DictateResult {
        val token = Settings.token(ctx)
            ?: return DictateResult.Retryable("No token set. Open the app and enter it in Settings", false)
        return send(Settings.baseUrl(ctx), token, upload)
    }

    /** Gives up when the upload stands still for [stallMs]. */
    fun send(baseUrl: String, token: String, upload: Upload, stallMs: Long = STALL_MS): DictateResult {
        val query = upload.style.api?.let { "?style=$it" }.orEmpty()
        val conn = try {
            URL("$baseUrl/v1/dictate$query").openConnection() as HttpURLConnection
        } catch (e: IOException) {
            return DictateResult.Retryable(e.message ?: "bad URL", false)
        }
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(upload.bytes.size)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", upload.contentType)
            conn.setRequestProperty("X-Client", "android")
            write(conn, upload.bytes, stallMs)

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 200 -> {
                    val json = JSONObject(body)
                    val ms = json.optJSONObject("ms")
                    val text = json.optString("text")
                    val empty = json.optBoolean("empty")
                    if (text.isEmpty() && !empty) throw JSONException("no text in it")
                    DictateResult.Ok(
                        text = text,
                        empty = empty,
                        cleaned = json.optBoolean("cleaned", true),
                        asrMs = ms?.optInt("asr") ?: 0,
                        cleanupMs = ms?.optInt("cleanup") ?: 0,
                    )
                }
                else -> failure(code, "$code ${errorText(body)}")
            }
        } catch (e: IOException) {
            DictateResult.Retryable(e.message ?: e.javaClass.simpleName, tryAnother = false, noSignal = true)
        } catch (e: JSONException) {
            DictateResult.Retryable("bad response: ${e.message}", false)
        } finally {
            conn.disconnect()
        }
    }

    /** Writing has no time limit of its own: on a connection that has gone quiet it can hang for many minutes. */
    private fun write(conn: HttpURLConnection, bytes: ByteArray, stallMs: Long) {
        val out = conn.outputStream
        val lastMove = AtomicLong(System.nanoTime())
        val guard = thread(isDaemon = true) {
            try {
                while (true) {
                    val left = stallMs - (System.nanoTime() - lastMove.get()) / 1_000_000
                    if (left <= 0) break
                    Thread.sleep(left)
                }
                conn.disconnect() // Makes the write fail.
            } catch (e: InterruptedException) {
                // The upload is done.
            }
        }
        try {
            for (start in bytes.indices step CHUNK) {
                out.write(bytes, start, minOf(CHUNK, bytes.size - start))
                lastMove.set(System.nanoTime())
            }
            out.close()
        } finally {
            guard.interrupt()
        }
    }

    /** What an answer other than 200 means for the recording. */
    fun failure(code: Int, message: String): DictateResult = when (code) {
        408 -> DictateResult.Retryable(message, tryAnother = false, noSignal = true) // The upload took too long.
        401, 403, 429 -> DictateResult.Retryable(message, tryAnother = false)
        else -> DictateResult.Retryable(message, tryAnother = true)
    }

    private fun errorText(body: String): String = try {
        val json = JSONObject(body)
        "${json.optString("error")}: ${json.optString("message")}"
    } catch (e: JSONException) {
        body.take(200)
    }
}
