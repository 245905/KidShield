package com.dominik.control.kidshield.utils

import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

fun formatDateTime(timestampMillis: Long): String {
    val date = Date(timestampMillis)
    val format = SimpleDateFormat("dd MMMM yyyy, HH:mm", Locale("pl", "PL"))
    return format.format(date)
}

fun Date.toDayBounds(zoneId: ZoneId = ZoneId.systemDefault()): Pair<Date, Date> {
    val localDate = this.toInstant().atZone(zoneId).toLocalDate()
    val startOfDay = Date.from(localDate.atStartOfDay(zoneId).toInstant())
    val nextDayStart = Date.from(localDate.plusDays(1).atStartOfDay(zoneId).toInstant())
    return startOfDay to nextDayStart
}
