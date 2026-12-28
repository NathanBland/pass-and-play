package io.github.nathanbland.passandplay.updates

import android.annotation.SuppressLint
import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Runs now and then without the app being open. */
@SuppressLint("SpecifyJobSchedulerIdRange") // Nothing else here schedules jobs.
class UpdateJob : JobService() {
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        running[params.jobId] = CoroutineScope(Dispatchers.Main).launch {
            AppUpdates.of(this@UpdateJob).runUnseen()
            jobFinished(params, false)
        }
        return true
    }

    override fun onNetworkChanged(params: JobParameters) = Unit

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }
}
