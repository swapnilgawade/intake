package app.intake.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Pure scheduling maths for medicine reminders, kept out of Android code so it can be tested. */
object ReminderTimes {
    /** Parses "08:00,20:00" into local times; bad entries are skipped. */
    fun parseTimes(csv: String): List<LocalTime> =
        csv.split(',').mapNotNull { runCatching { LocalTime.parse(it.trim()) }.getOrNull() }

    /** True when [daysMask] (bit 0 = Monday ... bit 6 = Sunday) includes [date]. */
    fun isScheduledOn(daysMask: Int, date: LocalDate): Boolean = daysMask and (1 shl (date.dayOfWeek.value - 1)) != 0

    /**
     * The next time at or after [nowMillis] that [time] falls on a scheduled day, within
     * [start]..[end] when given. Null if there is none in the next 14 days.
     */
    fun nextOccurrence(
        time: LocalTime,
        daysMask: Int,
        nowMillis: Long,
        zone: ZoneId = LocalDay.DEFAULT_ZONE,
        start: LocalDate? = null,
        end: LocalDate? = null,
    ): Long? {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        for (offset in 0L..14L) {
            val date = today.plusDays(offset)
            if (start != null && date < start) continue
            if (end != null && date > end) return null
            if (!isScheduledOn(daysMask, date)) continue
            val at = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
            if (at >= nowMillis) return at
        }
        return null
    }

    /** Whole days of supply left, or null when pills are not being counted. */
    fun daysLeft(pillCount: Int?, dosePerTime: Double, timesPerDay: Int): Int? {
        if (pillCount == null || dosePerTime <= 0 || timesPerDay <= 0) return null
        return (pillCount / (dosePerTime * timesPerDay)).toInt()
    }
}
