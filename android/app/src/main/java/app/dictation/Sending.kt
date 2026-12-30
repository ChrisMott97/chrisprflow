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
        val wav = Upload.wav(pcm)
        return wav to send(wav)
    }

    /**
     * Sends saved recordings in the order given. One the server cannot use stays for next time and does
     * not hold up the rest. With no network, or a rejected token, the others are left alone too.
     */
    fun saved(files: List<File>, send: (Upload) -> DictateResult, onText: (String) -> Unit) {
        for (f in files) {
            val upload = Upload.fromFile(f) ?: continue
            when (val outcome = send(upload)) {
                is DictateResult.Ok -> {
                    f.delete()
                    if (!outcome.empty) onText(outcome.text)
                }
                is DictateResult.Fatal -> f.delete()
                is DictateResult.Retryable -> if (!outcome.tryAnother) return
            }
        }
    }
}
