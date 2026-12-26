package com.dominik.control.kidshield.data.core.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dominik.control.kidshield.data.repository.SigMotionRepository
import com.dominik.control.kidshield.data.repository.StepCountRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

@HiltWorker
class UploadStepCountWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: StepCountRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {

        val pending = repository.getPendingStepCounts()
        if(pending.isEmpty()) return Result.success()

        repository.updateUploadingStepCounts(pending)

        return try {
            val resp = repository.uploadData(pending)
            if (resp.isSuccess) {
                repository.updateUploadedStepCounts(pending)
                Result.success()
            } else {
                withContext(NonCancellable) {
                    repository.updatePendingStepCounts(pending)
                }
                Result.retry()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                repository.updatePendingStepCounts(pending)
            }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                repository.updatePendingStepCounts(pending)
            }
            Result.retry()
        }
    }
}

@HiltWorker
class UploadSigMotionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: SigMotionRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {

        val pending = repository.getPendingSigMotions()
        if(pending.isEmpty()) return Result.success()

        repository.updateUploadingSigMotions(pending)

        return try {
            val resp = repository.uploadData(pending)
            if (resp.isSuccess) {
                repository.updateUploadedSigMotions(pending)
                Result.success()
            } else {
                withContext(NonCancellable) {
                    repository.updatePendingSigMotions(pending)
                }
                Result.retry()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                repository.updatePendingSigMotions(pending)
            }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                repository.updatePendingSigMotions(pending)
            }
            Result.retry()
        }
    }
}
