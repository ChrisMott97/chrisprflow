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
import android.widget.Toast
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

/**
 * Microphone foreground service. START records, and [LiveRecording] prepares the audio meanwhile. STOP (or the
 * 10 minute cap) ends the recording, uploads it and hands the text to [InsertionService], which inserts it into the
 * focused field or leaves it on the clipboard, in which case a notification is posted. After a successful
 * upload [Recovery] sends what earlier failures left behind. Without signal, [RetryJob] does that when it is back.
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
            ACTION_STOP -> finishRecording(styleIn(intent))
            else -> startRecording(styleIn(intent))
        }
        return START_NOT_STICKY
    }

    private fun startRecording(picked: Style?) {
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
        DictationState.picked = picked
        DictationState.update(Phase.RECORDING, "Recording…")
        main.postDelayed(capRunnable, MAX_RECORDING_MS)
    }

    /** [pickedNow]: the style picked to stop with. It replaces the one picked at the start. */
    private fun finishRecording(pickedNow: Style? = null) {
        if (DictationState.phase != Phase.RECORDING) return
        if (pickedNow != null) DictationState.picked = pickedNow
        val style = Styles.current(this)
        DictationState.picked = null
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
        val slow = Runnable { if (copy.length() >= pcm.size) say(SLOW) }
        main.postDelayed(slow, SLOW_MS)
        worker.execute {
            process(live, copy, pcm, stoppedAt, style)
            main.removeCallbacks(slow)
            main.post {
                // The next recording can already be running: it is allowed as soon as the text is in.
                if (active == copy) active = null
                if (DictationState.phase == Phase.IDLE) endService()
            }
        }
    }

    /** [copy] is the file of this recording. [stoppedAt] is when it ended, on the [SystemClock.elapsedRealtime] clock. */
    private fun process(live: LiveRecording, copy: File, pcm: ByteArray, stoppedAt: Long, style: Style) {
        val prepareStart = SystemClock.elapsedRealtime()
        val ready = live.finish(pcm)
        if (!ready.hasSpeech) {
            copy.delete()
            DictationState.update(Phase.IDLE, "No speech found")
            Notices.result(this, "No speech found")
            return
        }
        val built = Upload.build(ready.trimmed, ready.ogg, style)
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
            is DictateResult.Retryable -> {
                val saved = Recovery.keep(Recovery.pendingDir(this), copy, upload, pcm.size)
                record("failed")
                if (outcome.noSignal) RetryJob.schedule(this)
                val notice = Sending.notice(outcome, saved)
                DictationState.update(Phase.IDLE)
                Notices.waiting(this, notice)
                main.post { say(notice) }
            }
        }
    }

    /** Shows [text] over whatever app is open, and in this one. */
    private fun say(text: String) {
        DictationState.update(status = text)
        Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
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
            DictationState.picked = null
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
            .setContentTitle(text)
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
        private const val EXTRA_STYLE = "style"
        private const val CH_ONGOING = "ongoing"
        private const val ONGOING_ID = 1
        private const val MIN_SECONDS = 0.5
        private const val SLOW_MS = 12_000L // A note of four minutes takes less with a good connection.
        private const val SLOW = "This is taking a while. Your note is saved on this phone."
        const val MAX_RECORDING_MS = 10 * 60 * 1000L

        /** [style]: the one picked for this recording. Without it, the last one picked in the app that is open. */
        fun start(ctx: Context, style: Style? = null) {
            ctx.startForegroundService(intent(ctx, ACTION_START, style))
        }

        fun stop(ctx: Context, style: Style? = null) {
            ctx.startService(intent(ctx, ACTION_STOP, style))
        }

        private fun intent(ctx: Context, action: String, style: Style?) =
            Intent(ctx, RecordingService::class.java).setAction(action).putExtra(EXTRA_STYLE, style?.name)

        private fun styleIn(intent: Intent?) =
            intent?.getStringExtra(EXTRA_STYLE)?.let { name -> Style.entries.firstOrNull { it.name == name } }
    }
}
