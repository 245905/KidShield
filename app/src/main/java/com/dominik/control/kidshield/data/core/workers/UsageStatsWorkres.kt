package com.dominik.control.kidshield.data.core.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dominik.control.kidshield.data.core.providers.AppTimeProvider
import com.dominik.control.kidshield.data.model.domain.UploadTableType
import com.dominik.control.kidshield.data.model.domain.UploadedStatsEntity
import com.dominik.control.kidshield.data.repository.UploadedStatsRepository
import com.dominik.control.kidshield.data.repository.UsageStatsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

@HiltWorker
class UploadUsageStatsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: UsageStatsRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {

        val pending = repository.getPendingUsageStats()
        if(pending.isEmpty()) return Result.success()

        repository.updateUploadingUsageStats(pending)

        return try {
            val resp = repository.uploadData(pending)
            if (resp.isSuccess) {
                repository.updateUploadedUsageStats(pending)
                Result.success()
            } else {
                withContext(NonCancellable) {
                    repository.updatePendingUsageStats(pending)
                }
                Result.retry()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                repository.updatePendingUsageStats(pending)
            }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                repository.updatePendingUsageStats(pending)
            }
            Result.retry()
        }
    }
}

@HiltWorker
class GatherUsageStatsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: UsageStatsRepository,
    private val statusRepository: UploadedStatsRepository,
    private val provider: AppTimeProvider
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val localDate = LocalDate.now().minusDays(1)
        val yesterdayDate = Date.from(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant())

        val uploaded = statusRepository.getUploadedStatsByDateAndByTableType(yesterdayDate, UploadTableType.USAGE)
        if(uploaded == null){
            val data = provider.fetchUsageStats(true)
            if(data.isNotEmpty()) {
                statusRepository.insertUploadedStats(
                    UploadedStatsEntity(
                        date = yesterdayDate,
                        tableType = UploadTableType.USAGE
                    )
                )
                repository.replaceUsageStats(data, data.first().date)
            }
        }

        val data = provider.fetchUsageStats()
        if(data.isEmpty()) return Result.retry()
        repository.replaceUsageStats(data, data.first().date)
        return Result.success()
    }
}
