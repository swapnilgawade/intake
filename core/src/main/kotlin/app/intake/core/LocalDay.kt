package app.intake.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Timestamps are stored in UTC; a "day" follows the user's local time zone. */
object LocalDay {
    val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

    /** Start (inclusive) and end (exclusive) of [date] in [zone], as epoch milliseconds. */
    fun boundsMillis(date: LocalDate, zone: ZoneId = DEFAULT_ZONE): LongRange {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start until end
    }

    fun dateOf(epochMillis: Long, zone: ZoneId = DEFAULT_ZONE): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
}
