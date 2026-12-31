package app.dictation

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.format.DateFormat
import android.widget.Toast
import java.util.Date

/**
 * Keeps the floating [Bubble] over other apps while an editable field has focus, as reported by [InsertionService], and
 * mirrors [DictationState] in it. A tap starts or stops [RecordingService], and so does picking a [Style] in the menu
 * it turns into when held. Dropped on the target at the bottom or flicked down, it is snoozed for an hour. Its
 * notification then has a button that brings it back.
 * Having a visible overlay window is what lets this app start the microphone service from the background.
 */
class OverlayService : Service() {
    private var bubble: Bubble? = null
    private var snoozed = false
    private val main = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { main.post(::render) }
    private val snoozeOver = Runnable { render() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (bubble == null) {
            if (!canShow(this)) {
                stopSelf()
                return START_NOT_STICKY
            }
            ensureChannels()
            snoozed = Snooze.left(this) > 0
            startForeground(
                NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            bubble = Bubble(this, { startOrStop() }, ::onPick, ::onSnooze)
            DictationState.add(listener)
            Recovery.start(this) // The system restarts this service after the app died.
        }
        if (intent?.action == ACTION_WAKE) Snooze.clear(this)
        render()
        return START_STICKY
    }

    private fun onPick(style: Style) {
        Styles.remember(this, InsertionService.app, style)
        startOrStop(style)
        render()
    }

    /** [picked]: the style picked for this recording. Without it, the last one picked in this app. */
    private fun startOrStop(picked: Style? = null) {
        when (DictationState.phase) {
            Phase.RECORDING -> RecordingService.stop(this, picked)
            Phase.PROCESSING -> Unit
            Phase.IDLE ->
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    RecordingService.start(this, picked)
                } else {
                    startActivity(
                        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
        }
    }

    private fun onSnooze() {
        // A flick down is easily made by accident, so what was said so far is kept.
        if (DictationState.phase == Phase.RECORDING) RecordingService.stop(this)
        Snooze.start(this)
        Toast.makeText(this, "Snoozed until ${snoozeEnd()}. Bring it back from its notification.", Toast.LENGTH_LONG).show()
        render()
    }

    private fun render() {
        val bubble = bubble ?: return
        val left = Snooze.left(this)
        if (snoozed != left > 0) {
            snoozed = left > 0
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
        }
        main.removeCallbacks(snoozeOver)
        if (snoozed) main.postDelayed(snoozeOver, left + 50)
        val phase = DictationState.phase
        bubble.phase(phase, DictationState.delivered)
        bubble.style(Styles.current(this))
        // Shown only while an editable field has focus, and until a dictation in progress is finished.
        // With the accessibility service off, focus is unknown and the bubble stays up.
        bubble.show(!snoozed && (phase != Phase.IDLE || InsertionService.editableFocused != false))
    }

    override fun onDestroy() {
        DictationState.remove(listener)
        main.removeCallbacksAndMessages(null)
        bubble?.remove()
        bubble = null
        super.onDestroy()
    }

    private fun ensureChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CH, "Bubble", NotificationManager.IMPORTANCE_MIN))
        // Easier to find than the other one, because it has the button.
        manager.createNotificationChannel(
            NotificationChannel(CH_SNOOZED, "Bubble snoozed", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun snoozeEnd(): String = DateFormat.getTimeFormat(this).format(Date(Snooze.until(this)))

    private fun notification(): Notification {
        val b = Notification.Builder(this, if (snoozed) CH_SNOOZED else CH)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (snoozed) "Bubble snoozed until ${snoozeEnd()}" else "Bubble is on")
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 2, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        if (snoozed) {
            val wake = PendingIntent.getForegroundService(
                this, 3, Intent(this, OverlayService::class.java).setAction(ACTION_WAKE), PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(Notification.Action.Builder(null, "Bring back", wake).build())
            // Android folds an app's notifications together, which hides the button. A group of its own
            // prevents that on Android 14. Newer versions may still do it, so the whole row works too.
            b.setGroup(CH_SNOOZED).setContentText("Tap to bring it back").setContentIntent(wake)
        }
        return b.build()
    }

    companion object {
        private const val ACTION_WAKE = "app.dictation.WAKE_BUBBLE"
        private const val CH = "bubble"
        private const val CH_SNOOZED = "snoozed"
        private const val NOTIF_ID = 3

        fun canShow(ctx: Context) =
            Settings.bubbleEnabled(ctx) && android.provider.Settings.canDrawOverlays(ctx)

        /** Starts or stops the bubble to match the setting and the overlay permission. */
        fun sync(ctx: Context) {
            val i = Intent(ctx, OverlayService::class.java)
            if (canShow(ctx)) {
                ctx.startForegroundService(i)
            } else {
                Snooze.clear(ctx) // Off and on again in the settings also brings it back.
                ctx.stopService(i)
            }
        }
    }
}
