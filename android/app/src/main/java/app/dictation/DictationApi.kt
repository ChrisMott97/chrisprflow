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

    /** Show the error; the audio is not worth keeping (401, 413, 415). */
    data class Fatal(val message: String) : DictateResult

    /**
     * Keep the audio and retry later. [reachedServer] is true when the server answered with an error
     * (502, other 5xx), and false for no network, a timeout or a missing token.
     */
    data class Retryable(val message: String, val reachedServer: Boolean) : DictateResult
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
                code in 400..499 -> DictateResult.Fatal("$code ${errorText(body)}")
                else -> DictateResult.Retryable("$code ${errorText(body)}", true)
            }
        } catch (e: IOException) {
            DictateResult.Retryable(e.message ?: e.javaClass.simpleName, false)
        } catch (e: org.json.JSONException) {
            DictateResult.Retryable("bad response: ${e.message}", false)
        } finally {
            conn.disconnect()
        }
    }

    private fun errorText(body: String): String = try {
        val json = JSONObject(body)
        "${json.optString("error")}: ${json.optString("message")}"
    } catch (e: org.json.JSONException) {
        body.take(200)
    }
}
