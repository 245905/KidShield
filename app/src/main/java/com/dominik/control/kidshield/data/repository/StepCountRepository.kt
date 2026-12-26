package com.dominik.control.kidshield.data.repository

import android.content.Context
import com.dominik.control.kidshield.data.local.dao.StepCounterDao
import com.dominik.control.kidshield.data.model.domain.StepCountEntity
import com.dominik.control.kidshield.data.model.domain.UploadStatusType
import com.dominik.control.kidshield.data.remote.datasource.StepCountRemoteDataSource
import com.dominik.control.kidshield.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.core.content.edit

interface StepCountRepository {
    suspend fun insertStepCount(stepCount: StepCountEntity): Long
    suspend fun insertStepCounts(stepCounts: List<StepCountEntity>): List<Long>
    suspend fun uploadData(data: List<StepCountEntity>): Result<Unit>
    suspend fun downloadData(): Result<List<StepCountEntity>>
    suspend fun getAllStepCounts(): List<StepCountEntity>
    suspend fun deleteStepCounts(data: List<StepCountEntity>): Int
    suspend fun deleteAllStepCounts()
    suspend fun getStepCountsNewerThan(timestamp: Long): List<StepCountEntity>
    suspend fun getStepCountsInInterval(startTime: Long, endTime: Long): List<StepCountEntity>
    suspend fun getPendingStepCounts(): List<StepCountEntity>
    suspend fun updateUploadedStepCounts(data: List<StepCountEntity>): Int
    suspend fun updateUploadingStepCounts(data: List<StepCountEntity>): Int
    suspend fun updatePendingStepCounts(data: List<StepCountEntity>): Int
    suspend fun recordRawStepCount(rawStepsSinceBoot: Long, timestamp: Long)
    suspend fun getTotalStepsInInterval(startTime: Long, endTime: Long): Long
}

class StepCountRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context,
    private val remote: StepCountRemoteDataSource,
    private val dao: StepCounterDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : StepCountRepository{

    private val prefs = context.getSharedPreferences("step_tracker_prefs", Context.MODE_PRIVATE)
    private val baselineMutex = Mutex()

    override suspend fun insertStepCount(stepCount: StepCountEntity): Long {
        return dao.insertStepCount(stepCount)
    }

    override suspend fun insertStepCounts(stepCounts: List<StepCountEntity>): List<Long> {
        return dao.insertStepCounts(stepCounts)
    }

    override suspend fun uploadData(data: List<StepCountEntity>): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                remote.uploadData(data)
            }
        }

    override suspend fun downloadData(): Result<List<StepCountEntity>> =
        withContext(ioDispatcher) {
            runCatching {
                remote.downloadData()
            }
        }

    override suspend fun getAllStepCounts(): List<StepCountEntity> {
        return dao.getAllStepCounts()
    }

    override suspend fun deleteStepCounts(data: List<StepCountEntity>): Int {
        return dao.deleteStepCounts(data)
    }

    override suspend fun deleteAllStepCounts() {
        dao.deleteAll()
    }

    override suspend fun getStepCountsNewerThan(timestamp: Long): List<StepCountEntity> {
        return dao.getStepCountsNewerThan(timestamp)
    }

    override suspend fun getStepCountsInInterval(startTime: Long, endTime: Long ): List<StepCountEntity> {
        return dao.getStepCountsInInterval(startTime, endTime)
    }

    override suspend fun getPendingStepCounts(): List<StepCountEntity> {
        return dao.getStepCountsByStatus(UploadStatusType.PENDING)
    }

    override suspend fun updateUploadedStepCounts(data: List<StepCountEntity>): Int {
        val uploaded = data.map { it.copy(status = UploadStatusType.UPLOADED) }
        return dao.updateStepCounts(uploaded)
    }

    override suspend fun updateUploadingStepCounts(data: List<StepCountEntity>): Int {
        val uploading = data.map { it.copy(status = UploadStatusType.UPLOADING) }
        return dao.updateStepCounts(uploading)
    }

    override suspend fun updatePendingStepCounts(data: List<StepCountEntity>): Int {
        val pending = data.map { it.copy(status = UploadStatusType.PENDING) }
        return dao.updateStepCounts(pending)
    }

    override suspend fun recordRawStepCount(rawStepsSinceBoot: Long, timestamp: Long) {
        withContext(ioDispatcher) {
            baselineMutex.withLock {
                val lastRaw = prefs.getLong(KEY_LAST_RAW_STEPS, -1L)

                val delta = when {
                    lastRaw < 0L -> 0L
                    rawStepsSinceBoot < lastRaw -> rawStepsSinceBoot
                    else -> rawStepsSinceBoot - lastRaw
                }

                prefs.edit() { putLong(KEY_LAST_RAW_STEPS, rawStepsSinceBoot) }

                if (delta <= 0L) return@withLock

                val bucketTimestamp = (timestamp / BUCKET_MILLIS) * BUCKET_MILLIS
                val existingPending = dao.getPendingBucket(bucketTimestamp)

                if (existingPending != null) {
                    dao.updateStepCount(
                        existingPending.copy(steps = existingPending.steps + delta)
                    )
                } else {
                    dao.insertStepCount(
                        StepCountEntity(
                            steps = delta,
                            timestamp = bucketTimestamp,
                            status = UploadStatusType.PENDING
                        )
                    )
                }
            }
        }
    }

    override suspend fun getTotalStepsInInterval(startTime: Long, endTime: Long): Long {
        return dao.getTotalStepsInInterval(startTime, endTime) ?: 0L
    }

    companion object {
        private const val KEY_LAST_RAW_STEPS = "last_raw_steps_since_boot"
        private const val BUCKET_MILLIS = 60_000L // 1-minute aggregation window
    }
}
