package com.shroudlabs.shroud.feature.publish

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.shroudlabs.shroud.core.domain.ProjectId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Publishes that wait for the network (ARCHITECTURE §5). They survive leaving Shroud and process death. */
interface PublishQueue {
    /** Projects with a publish waiting or running from the queue. */
    val queued: Flow<Set<ProjectId>>

    /** Adds [id] unless it is already waiting or running. */
    fun enqueue(id: ProjectId)

    fun cancel(id: ProjectId)
}

/** One unique WorkManager job per project, run by [PublishWorker] once a network is connected. */
class WorkManagerPublishQueue(private val workManager: () -> WorkManager) : PublishQueue {
    override val queued: Flow<Set<ProjectId>> = workManager().getWorkInfosByTagFlow(TAG)
        .map { infos ->
            infos.filterNot { it.state.isFinished }
                .mapNotNull { info -> info.tags.firstNotNullOfOrNull { it.removePrefixOrNull(PROJECT_TAG_PREFIX) } }
                .map(::ProjectId)
                .toSet()
        }
        .distinctUntilChanged()

    override fun enqueue(id: ProjectId) {
        val request = OneTimeWorkRequestBuilder<PublishWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInputData(workDataOf(PublishWorker.KEY_PROJECT to id.value))
            .addTag(TAG)
            .addTag(PROJECT_TAG_PREFIX + id.value)
            .build()
        // KEEP: a publish already waiting or running (the worker itself) stays as it is.
        workManager().enqueueUniqueWork(uniqueName(id), ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel(id: ProjectId) {
        workManager().cancelUniqueWork(uniqueName(id))
    }

    private fun uniqueName(id: ProjectId) = "publish-${id.value}"

    private fun String.removePrefixOrNull(prefix: String): String? = if (startsWith(prefix)) removePrefix(prefix) else null

    private companion object {
        const val TAG = "publish"
        const val PROJECT_TAG_PREFIX = "publish-project:"
        const val BACKOFF_SECONDS = 30L
    }
}

/** Runs a queued publish. Waiting for the network again (or for a change under review) is a retry. */
class PublishWorker(
    context: Context,
    params: WorkerParameters,
    private val publisher: Publisher,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_PROJECT)?.let(::ProjectId) ?: return Result.failure()
        return when (publisher.publishQueued(id)) {
            Publisher.QueuedOutcome.Done -> Result.success()
            Publisher.QueuedOutcome.TryLater -> Result.retry()
        }
    }

    companion object {
        const val KEY_PROJECT = "project"
    }
}
