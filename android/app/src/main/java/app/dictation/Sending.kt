package app.dictation

import java.io.File

/** What to do when a recording cannot be used as sent. [DictationApi] does the actual sending. */
object Sending {
    /**
     * Sends a new recording. If the server answers but cannot use the compressed one, it goes again as a
     * WAV made from [pcm], because the compressed file itself may be the problem. Returns the last form
     * sent, which is the one to keep for a retry.
     */
    fun fresh(
        upload: Upload,
        pcm: ByteArray,
        send: (Upload) -> DictateResult,
    ): Pair<Upload, DictateResult> {
        val first = send(upload)
        val serverFailed = first is DictateResult.Retryable && first.tryAnother
        if (!serverFailed || upload.extension == "wav") return upload to first
        val wav = Upload.wav(pcm, upload.style)
        return wav to send(wav)
    }

    /** What to tell Chris after [failure]. [saved] is false when the phone had no space for the whole recording. */
    fun notice(failure: DictateResult.Retryable, saved: Boolean): String {
        val what = if (failure.noSignal) "No signal" else "Error: ${failure.message}"
        return when {
            !saved -> "$what, and no space on the phone to save it."
            failure.noSignal -> "$what. Saved, will send later."
            else -> "$what. Saved, will try again with the next dictation."
        }
    }

    /**
     * Sends saved recordings in the order given. One the server cannot use stays for next time and does
     * not hold up the rest. With no network, or a rejected token, the others are left alone too. [onText] has to
     * store the text: the recording is deleted after it. Returns true when the rest is waiting for signal.
     */
    fun saved(files: List<File>, send: (Upload) -> DictateResult, onText: (File, String) -> Unit): Boolean {
        for (f in files) {
            val upload = Upload.fromFile(f) ?: continue
            when (val outcome = send(upload)) {
                is DictateResult.Ok -> {
                    if (!outcome.empty) onText(f, outcome.text)
                    f.delete()
                }
                is DictateResult.Retryable -> if (!outcome.tryAnother) return outcome.noSignal
            }
        }
        return false
    }
}
