package app.dictation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** The notifications that carry a result. */
object Notices {
    private const val CHANNEL = "result"
    private const val LATEST = 2
    private const val WAITING = 4 // 3 is the bubble's.

    /** Shows [text]. Each [id] replaces its own last notification. */
    fun result(ctx: Context, text: String, id: Int = LATEST) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Results", NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(
            id,
            Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(ctx.getString(R.string.app_name))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build(),
        )
    }

    /** Says that a recording is waiting to be sent. Stays until none is. */
    fun waiting(ctx: Context, text: String) = result(ctx, text, WAITING)

    fun clearWaiting(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(WAITING)

    fun clearLatest(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(LATEST)

    fun nextId() = (System.currentTimeMillis() % 100_000).toInt() + 100

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
