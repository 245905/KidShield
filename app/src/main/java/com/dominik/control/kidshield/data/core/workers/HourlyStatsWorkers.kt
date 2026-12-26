package com.dominik.control.kidshield.data.core.workers

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dominik.control.kidshield.data.core.providers.AppTimeProvider
import com.dominik.control.kidshield.data.model.domain.UploadTableType
import com.dominik.control.kidshield.data.model.domain.UploadedStatsEntity
import com.dominik.control.kidshield.data.repository.AppInfoRepository
import com.dominik.control.kidshield.data.repository.HourlyStatsRepository
import com.dominik.control.kidshield.data.repository.UploadedStatsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

@HiltWorker
class UploadHourlyStatsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: HourlyStatsRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        Log.d("DEBUG_HOURLY_STATS", "doWork: ${repository.getAllHourlyStats()}")

        val pending = repository.getPendingHourlyStats()
        if(pending.isEmpty()) return Result.success()

        repository.updateUploadingHourlyStats(pending)

        return try {
            val resp = repository.uploadData(pending)
            if (resp.isSuccess) {
                repository.updateUploadedHourlyStats(pending)
                Result.success()
            } else {
                withContext(NonCancellable) {
                    repository.updatePendingHourlyStats(pending)
                }
                Result.retry()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                repository.updatePendingHourlyStats(pending)
            }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable) {
                repository.updatePendingHourlyStats(pending)
            }
            Result.retry()
        }
    }
}

@HiltWorker
class GatherHourlyStatsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: HourlyStatsRepository,
    private val statusRepository: UploadedStatsRepository,
    private val provider: AppTimeProvider
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val localDate = LocalDate.now().minusDays(1)
        val yesterdayDate = Date.from(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant())

        val uploaded = statusRepository.getUploadedStatsByDateAndByTableType(yesterdayDate, UploadTableType.HOURLY)
        if(uploaded == null){
            val data = provider.fetchUsageEvents(previousDay = true)
            if(data.isNotEmpty()) {
                statusRepository.insertUploadedStats(
                    UploadedStatsEntity(
                        date = yesterdayDate,
                        tableType = UploadTableType.HOURLY
                    )
                )
                repository.replaceHourlyStats(data, data.first().date)
            }
        }

        val data = provider.fetchUsageEvents()
        if(data.isEmpty()) return Result.retry()
        repository.replaceHourlyStats(data, data.first().date)
        return Result.success()
    }
}
