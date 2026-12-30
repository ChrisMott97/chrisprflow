package app.dictation

import org.junit.Assert.assertEquals
import org.junit.Test

class DictationApiTest {
    @Test
    fun aRejectedTokenOrARateLimitKeepsTheRecording() {
        for (code in listOf(401, 403, 429)) {
            assertEquals(DictateResult.Retryable("$code no", tryAnother = false), DictationApi.failure(code, "$code no"))
        }
    }

    @Test
    fun audioTheServerCanNeverUseIsNotKept() {
        for (code in listOf(400, 413, 415)) {
            assertEquals(DictateResult.Fatal("$code no"), DictationApi.failure(code, "$code no"))
        }
    }

    @Test
    fun aServerErrorKeepsTheRecordingAndTriesTheOthers() {
        for (code in listOf(500, 502, 503)) {
            assertEquals(DictateResult.Retryable("$code no", tryAnother = true), DictationApi.failure(code, "$code no"))
        }
    }
}
