package vn.nguyenvanhoa.lichsenhong

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract

/** Chạy lại lịch nhắc ngay khi lịch trên máy thay đổi (Outlook/Google đồng bộ về), kể cả khi app đang đóng. */
class CalSyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try { Reminders.scheduleAll(applicationContext) } catch (_: Exception) {}
            schedule(applicationContext)
            jobFinished(params, false)
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val ID = 4242
        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val job = JobInfo.Builder(ID, ComponentName(ctx, CalSyncJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(1500)
                .setTriggerContentMaxDelay(8000)
                .build()
            try { js.schedule(job) } catch (_: Exception) {}
        }
        fun cancel(ctx: Context) { try { ctx.getSystemService(JobScheduler::class.java)?.cancel(ID) } catch (_: Exception) {} }
    }
}
