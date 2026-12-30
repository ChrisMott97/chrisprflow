package app.dictation

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Sends saved recordings once there is a connection. Android starts it, also when the app is not running or the phone
 * was restarted. While the signal is too weak it tries again after 1 minute, then 2 more, 3 more and so on.
 */
class RetryJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread { jobFinished(params, Recovery.run(applicationContext)) }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val ID = 1
        private const val FIRST_WAIT_MS = 15_000L
        private const val STEP_MS = 60_000L

        fun schedule(ctx: Context) {
            val job = JobInfo.Builder(ID, ComponentName(ctx, RetryJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(FIRST_WAIT_MS)
                .setBackoffCriteria(STEP_MS, JobInfo.BACKOFF_POLICY_LINEAR)
                .setPersisted(true)
                .build()
            ctx.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}
