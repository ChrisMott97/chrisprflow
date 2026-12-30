package app.dictation

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface DictateResult {
    /** [asrMs] and [cleanupMs] are the server's own timings, 0 when it does not report them. */
    data class Ok(
        val text: String,
        val empty: Boolean,
        val cleaned: Boolean,
        val asrMs: Int,
        val cleanupMs: Int,
    ) : DictateResult

    /** Show the error; the server can never use this audio (413, 415). */
    data class Fatal(val message: String) : DictateResult

    /**
     * Keep the audio and retry later. [tryAnother] is true when the server failed on this audio (502, other 5xx), so
     * another form of it, or another recording, may still work now. It is false for no network, a timeout, a rate
     * limit, and a missing or rejected token.
     */
    data class Retryable(val message: String, val tryAnother: Boolean) : DictateResult
}

object DictationApi {
    fun dictate(ctx: Context, upload: Upload): DictateResult {
        val token = Settings.token(ctx)
            ?: return DictateResult.Retryable("No token set. Open the app and enter it in Settings", false)
        val conn = try {
            URL("${Settings.baseUrl(ctx)}/v1/dictate").openConnection() as HttpURLConnection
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
            conn.outputStream.use { it.write(upload.bytes) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 200 -> {
                    val json = JSONObject(body)
                    val ms = json.optJSONObject("ms")
                    DictateResult.Ok(
                        text = json.optString("text"),
                        empty = json.optBoolean("empty"),
                        cleaned = json.optBoolean("cleaned", true),
                        asrMs = ms?.optInt("asr") ?: 0,
                        cleanupMs = ms?.optInt("cleanup") ?: 0,
                    )
                }
                else -> failure(code, "$code ${errorText(body)}")
            }
        } catch (e: IOException) {
            DictateResult.Retryable(e.message ?: e.javaClass.simpleName, false)
        } catch (e: org.json.JSONException) {
            DictateResult.Retryable("bad response: ${e.message}", false)
        } finally {
            conn.disconnect()
        }
    }

    /** What an answer other than 200 means for the recording. */
    fun failure(code: Int, message: String): DictateResult = when (code) {
        401, 403, 429 -> DictateResult.Retryable(message, tryAnother = false)
        in 400..499 -> DictateResult.Fatal(message)
        else -> DictateResult.Retryable(message, tryAnother = true)
    }

    private fun errorText(body: String): String = try {
        val json = JSONObject(body)
        "${json.optString("error")}: ${json.optString("message")}"
    } catch (e: org.json.JSONException) {
        body.take(200)
    }
}
