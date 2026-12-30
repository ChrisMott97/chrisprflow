package app.dictation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Microphone foreground service. START records, and [LiveRecording] prepares the audio meanwhile. STOP (or the
 * 10 minute cap) ends the recording, uploads it and hands the text to [InsertionService], which inserts it into the
 * focused field or leaves it on the clipboard, in which case a notification is posted. After a successful
 * upload [Recovery] sends what earlier failures left behind.
 */
class RecordingService : Service() {
    private val recorder = Recorder()
    private var live: LiveRecording? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val capRunnable = Runnable { finishRecording() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> finishRecording()
            else -> startRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (DictationState.phase != Phase.IDLE) return
        ensureChannel()
        startForeground(
            ONGOING_ID, ongoing("Recording…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        // Made active before the file exists, so that Recovery never takes it for a leftover.
        val copy = File(Recovery.recordingDir(this), "${System.currentTimeMillis()}.pcm")
        active = copy
        val live = LiveRecording(copy, { SileroVad(this) }, { OpusEncoder(cacheDir) })
        this.live = live
        try {
            recorder.start(live::add)
        } catch (e: Exception) {
            live.abandon(deleteCopy = true)
            active = null
            DictationState.update(Phase.IDLE, "Cannot record: ${e.message}")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        DictationState.startedAt = SystemClock.elapsedRealtime()
        DictationState.update(Phase.RECORDING, "Recording…")
        main.postDelayed(capRunnable, MAX_RECORDING_MS)
    }

    private fun finishRecording() {
        if (DictationState.phase != Phase.RECORDING) return
        val stoppedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(capRunnable)
        val pcm = recorder.stop()
        val live = live!!
        val copy = active!!
        if (Wav.durationSeconds(pcm) < MIN_SECONDS) {
            live.abandon(deleteCopy = true)
            active = null
            DictationState.update(Phase.IDLE, "Too short, discarded")
            endService()
            return
        }
        DictationState.update(Phase.PROCESSING, "Transcribing…")
        notify(ONGOING_ID, ongoing("Transcribing…"))
        worker.execute {
            process(live, copy, pcm, stoppedAt)
            main.post {
                // The next recording can already be running: it is allowed as soon as the text is in.
                if (active == copy) active = null
                if (DictationState.phase == Phase.IDLE) endService()
            }
        }
    }

    /** [copy] is the file of this recording. [stoppedAt] is when it ended, on the [SystemClock.elapsedRealtime] clock. */
    private fun process(live: LiveRecording, copy: File, pcm: ByteArray, stoppedAt: Long) {
        val prepareStart = SystemClock.elapsedRealtime()
        val ready = live.finish(pcm)
        if (!ready.hasSpeech) {
            copy.delete()
            DictationState.update(Phase.IDLE, "No speech found")
            Notices.result(this, "No speech found")
            return
        }
        val built = Upload.build(ready.trimmed, ready.ogg)
        val requestStart = SystemClock.elapsedRealtime()
        val (upload, outcome) = Sending.fresh(built, ready.trimmed) { DictationApi.dictate(this, it) }
        val requestEnd = SystemClock.elapsedRealtime()

        fun record(result: String, asrMs: Int = 0, cleanupMs: Int = 0) {
            val timing = Timing(
                result = result,
                stopToTextMs = SystemClock.elapsedRealtime() - stoppedAt,
                prepareMs = requestStart - prepareStart,
                requestMs = requestEnd - requestStart,
                asrMs = asrMs,
                cleanupMs = cleanupMs,
                uploadBytes = upload.bytes.size,
                audioSeconds = Wav.durationSeconds(ready.trimmed),
                format = upload.extension,
            )
            // Not filesDir: adb can read this folder in a release build too.
            Timings.append(getExternalFilesDir(null), timing.line(Instant.now()))
        }

        when (outcome) {
            is DictateResult.Ok -> {
                copy.delete()
                if (outcome.empty) {
                    record("empty", outcome.asrMs, outcome.cleanupMs)
                    DictationState.update(Phase.IDLE, "No speech found")
                    Notices.result(this, "No speech found")
                } else {
                    val path = InsertionService.insert(this, outcome.text)
                    record(if (outcome.cleaned) "ok" else "uncleaned", outcome.asrMs, outcome.cleanupMs)
                    val what = when (path) {
                        InsertPath.DIRECT -> "Inserted"
                        InsertPath.PASTE -> "Pasted"
                        InsertPath.CLIPBOARD -> "Copied to clipboard"
                    }
                    DictationState.update(
                        Phase.IDLE, if (outcome.cleaned) what else "$what (cleanup skipped)", outcome.text,
                    )
                    // The notification is for text that did not reach a field.
                    if (path == InsertPath.CLIPBOARD) Notices.result(this, outcome.text) else Notices.clearLatest(this)
                }
                Recovery.start(this)
            }
            is DictateResult.Fatal -> {
                copy.delete()
                record("rejected")
                DictationState.update(Phase.IDLE, "Error: ${outcome.message}")
                Notices.result(this, "Error: ${outcome.message}")
            }
            is DictateResult.Retryable -> {
                saveForRetry(copy, upload)
                record("failed")
                DictationState.update(Phase.IDLE, "Error: ${outcome.message}. Audio saved.")
                Notices.result(this, "Error: ${outcome.message}. Audio saved for retry.")
            }
        }
    }

    /** Swaps [copy], made while recording, for the one that is ready to send. If that fails, Recovery uses the copy. */
    private fun saveForRetry(copy: File, upload: Upload) {
        try {
            Recovery.save(Recovery.pendingDir(this), copy.nameWithoutExtension, upload)
            copy.delete()
        } catch (e: Exception) {
            // Most likely the storage is full.
        }
    }

    private fun endService() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(capRunnable)
        if (DictationState.phase == Phase.RECORDING) {
            recorder.stop()
            live?.abandon(deleteCopy = false) // Recovery sends it the next time it runs.
            active = null
        }
        if (DictationState.phase != Phase.PROCESSING) DictationState.update(Phase.IDLE)
        worker.shutdown()
        super.onDestroy()
    }

    private fun ensureChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH_ONGOING, "Recording", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun ongoing(text: String): Notification {
        val b = Notification.Builder(this, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Dictation")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(Notices.openApp(this))
        if (DictationState.phase == Phase.RECORDING || text.startsWith("Recording")) {
            val stop = PendingIntent.getService(
                this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(Notification.Action.Builder(null, "Stop", stop).build())
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis())
        }
        return b.build()
    }

    private fun notify(id: Int, n: Notification) {
        getSystemService(NotificationManager::class.java).notify(id, n)
    }

    companion object {
        /** The file of the recording that is running or being processed. */
        @Volatile var active: File? = null
            private set

        const val ACTION_START = "app.dictation.START"
        const val ACTION_STOP = "app.dictation.STOP"
        private const val CH_ONGOING = "ongoing"
        private const val ONGOING_ID = 1
        private const val MIN_SECONDS = 0.5
        const val MAX_RECORDING_MS = 10 * 60 * 1000L

        fun start(ctx: Context) {
            ctx.startForegroundService(
                Intent(ctx, RecordingService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }
}
