package com.omniclipper.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omniclipper.app.data.ClipRepository
import com.omniclipper.app.data.SettingsStore
import com.omniclipper.app.social.PostCoordinator
import java.util.concurrent.TimeUnit

class AutoPostWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsStore.get(applicationContext).current()
        val repo = ClipRepository.get(applicationContext)
        val coordinator = PostCoordinator(applicationContext)

        val (allowed, reason) = coordinator.canAutoPostNow()
        if (!allowed) {
            repo.setStatus("Auto-post paused: $reason")
            return Result.success()
        }

        val candidates = repo.pendingAutoPostClips(settings.minAutoPostScore)
        if (candidates.isEmpty()) {
            return Result.success()
        }

        val nextClip = candidates.first()
        repo.setStatus("Auto-posting \"${nextClip.title}\"...")
        coordinator.postClipToAllConnectedTargets(nextClip)

        if (candidates.size > 1) {
            enqueueDelayed(applicationContext, settings.minSpacingMinutes.toLong())
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "omniclipper_autopost"

        fun enqueueNow(context: Context) {
            enqueueDelayed(context, 0L)
        }

        fun enqueueDelayed(context: Context, delayMinutes: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<AutoPostWorker>()
                .setConstraints(constraints)
                .apply {
                    if (delayMinutes > 0L) setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                }
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
