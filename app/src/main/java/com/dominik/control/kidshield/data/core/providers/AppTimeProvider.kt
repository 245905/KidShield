package com.dominik.control.kidshield.data.core.providers

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import com.dominik.control.kidshield.data.model.domain.HourlyStatsEntity
import com.dominik.control.kidshield.data.model.domain.UploadStatusType
import com.dominik.control.kidshield.data.model.domain.UsageStatsEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date

class AppTimeProvider(context: Context) {
    private val usageStatsManager =
        context.applicationContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    private fun resolveTimeRange(
        previousDay: Boolean,
        zoneId: ZoneId,
        exclusiveEnd: Boolean
    ): Pair<Long, Long> {
        val todayStart = LocalDate.now(zoneId)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()

        return if (!previousDay) {
            todayStart to System.currentTimeMillis()
        } else {
            val yesterdayStart = LocalDate.now(zoneId)
                .minusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()

            val yesterdayEnd = if (exclusiveEnd) todayStart else todayStart - 1L
            yesterdayStart to yesterdayEnd
        }
    }

    fun fetchUsageStats(previousDay: Boolean = false): List<UsageStatsEntity> {
        val zoneId = ZoneId.systemDefault()
        val (startTime, endTime) = resolveTimeRange(
            previousDay = previousDay,
            zoneId = zoneId,
            exclusiveEnd = false
        )

        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startTime,
            endTime
        ).orEmpty()

        val targetDate = Date(startTime)

        return stats
            .groupBy { it.packageName }
            .mapNotNull { (packageName, packageStats) ->
                val totalForeground = packageStats.sumOf { it.totalTimeInForeground }
                val totalVisible = packageStats.sumOf { it.totalTimeVisible }
                val lastTimeUsed = packageStats.maxOfOrNull { it.lastTimeUsed } ?: 0L

                if (totalForeground <= 0L && totalVisible <= 0L) return@mapNotNull null

                UsageStatsEntity(
                    date = targetDate,
                    packageName = packageName,
                    lastTimeUsed = lastTimeUsed,
                    totalTimeInForeground = totalForeground,
                    totalTimeVisible = totalVisible,
                    status = UploadStatusType.PENDING
                )
            }
    }

    fun fetchUsageEvents(
        interestedPackages: Set<String>? = null,
        lookBack: Long = 1000L * 60 * 60,
        previousDay: Boolean = false
    ): List<HourlyStatsEntity> {
        val zoneId = ZoneId.systemDefault()
        val (startTime, endTime) = resolveTimeRange(
            previousDay = previousDay,
            zoneId = zoneId,
            exclusiveEnd = true
        )

        val hourlyBuckets = LongArray(24)
        val hourlyBucketsPerPackage = mutableMapOf<String, LongArray>()

        fun getPackageIfInterested(pkg: String?): String? {
            if (pkg == null) return null
            if (interestedPackages == null || pkg in interestedPackages) return pkg
            return null
        }

        fun addDurationToHourlyBuckets(start: Long, end: Long, packageName: String?) {
            var cur = start
            while (cur < end) {
                val zoned = Instant.ofEpochMilli(cur).atZone(zoneId)
                val startOfNextHour = zoned.truncatedTo(ChronoUnit.HOURS).plusHours(1)
                val hourEndMs = minOf(end, startOfNextHour.toInstant().toEpochMilli())
                val hourIndex = zoned.hour // 0..23
                val delta = hourEndMs - cur

                if (delta <= 0L) break

                hourlyBuckets[hourIndex] += delta

                if (packageName != null) {
                    val arr = hourlyBucketsPerPackage.getOrPut(packageName) { LongArray(24) }
                    arr[hourIndex] += delta
                }

                cur = hourEndMs
            }
        }

        var currentForegroundPkg: String? = null
        var currentForegroundClass: String? = null
        var currentForegroundStart = -1L
        var screenInteractive = true
        var screenUnlocked = true

        fun isActive(): Boolean = screenInteractive && screenUnlocked

        fun isMatchingCurrentActivity(event: UsageEvents.Event): Boolean {
            if (event.packageName != currentForegroundPkg) return false
            val eventClass = event.className
            return currentForegroundClass == null || eventClass == null || eventClass == currentForegroundClass
        }

        fun flushCurrent(untilTime: Long) {
            if (isActive() && currentForegroundPkg != null && currentForegroundStart in 0L until untilTime) {
                addDurationToHourlyBuckets(
                    currentForegroundStart,
                    untilTime,
                    getPackageIfInterested(currentForegroundPkg)
                )
            }
            currentForegroundStart = -1L
        }

        // 1. Odtworzenie stanu początkowego przed startTime
        val preStart = maxOf(0L, startTime - lookBack)
        val preEvents = usageStatsManager.queryEvents(preStart, startTime)
        if (preEvents != null) {
            val preEvent = UsageEvents.Event()
            while (preEvents.hasNextEvent()) {
                preEvents.getNextEvent(preEvent)
                when (preEvent.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        currentForegroundPkg = preEvent.packageName
                        currentForegroundClass = preEvent.className
                    }

                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        if (isMatchingCurrentActivity(preEvent)) {
                            currentForegroundPkg = null
                            currentForegroundClass = null
                        }
                    }

                    UsageEvents.Event.KEYGUARD_HIDDEN -> screenUnlocked = true
                    UsageEvents.Event.KEYGUARD_SHOWN -> screenUnlocked = false
                    UsageEvents.Event.SCREEN_INTERACTIVE -> screenInteractive = true
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> screenInteractive = false

                    UsageEvents.Event.DEVICE_SHUTDOWN -> {
                        currentForegroundPkg = null
                        currentForegroundClass = null
                        screenInteractive = false
                    }
                }
            }
        }

        if (isActive() && currentForegroundPkg != null) {
            currentForegroundStart = startTime
        }

        val events = usageStatsManager.queryEvents(startTime, endTime)
        if (events != null) {
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val t = event.timeStamp.coerceIn(startTime, endTime)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        flushCurrent(t)
                        currentForegroundPkg = event.packageName
                        currentForegroundClass = event.className
                        currentForegroundStart = if (isActive()) t else -1L
                    }

                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        if (isMatchingCurrentActivity(event)) {
                            flushCurrent(t)
                            currentForegroundPkg = null
                            currentForegroundClass = null
                        }
                    }

                    UsageEvents.Event.KEYGUARD_HIDDEN -> {
                        screenUnlocked = true
                        if (isActive() && currentForegroundPkg != null && currentForegroundStart < 0L) {
                            currentForegroundStart = t
                        }
                    }

                    UsageEvents.Event.KEYGUARD_SHOWN -> {
                        flushCurrent(t)
                        screenUnlocked = false
                    }

                    UsageEvents.Event.SCREEN_INTERACTIVE -> {
                        screenInteractive = true
                        if (isActive() && currentForegroundPkg != null && currentForegroundStart < 0L) {
                            currentForegroundStart = t
                        }
                    }

                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        flushCurrent(t)
                        screenInteractive = false
                    }

                    UsageEvents.Event.DEVICE_SHUTDOWN -> {
                        flushCurrent(t)
                        currentForegroundPkg = null
                        currentForegroundClass = null
                        screenInteractive = false
                    }
                }
            }
        }

        flushCurrent(endTime)

        val targetDate = Date(startTime)

        val hourlyStatsList = hourlyBuckets.mapIndexed { hourIndex, totalMs ->
            HourlyStatsEntity(
                date = targetDate,
                hour = hourIndex,
                totalTime = totalMs,
                packageName = null,
                status = UploadStatusType.PENDING
            )
        }

        val hourlyStatsPerPackageList = hourlyBucketsPerPackage.flatMap { (packageName, buckets) ->
            buckets.indices.mapNotNull { hourIndex ->
                val totalMs = buckets[hourIndex]
                if (totalMs <= 0L) return@mapNotNull null
                HourlyStatsEntity(
                    date = targetDate,
                    hour = hourIndex,
                    totalTime = totalMs,
                    packageName = packageName,
                    status = UploadStatusType.PENDING
                )
            }
        }

        val combinedStats = hourlyStatsList + hourlyStatsPerPackageList

        Log.d("DEBUG_HOURLY_STATS", "fetchUsageEvents Total Compiled: ${combinedStats.size}")
        Log.d("DEBUG_HOURLY_STATS", "fetchUsageEvents Global Only: ${hourlyStatsList.size}")
        Log.d("DEBUG_HOURLY_STATS", "fetchUsageEvents Per Package Only: ${hourlyStatsPerPackageList.size}")

        return combinedStats
    }
}
