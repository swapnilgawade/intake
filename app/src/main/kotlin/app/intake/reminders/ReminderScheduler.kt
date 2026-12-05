package app.intake.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import app.intake.core.ReminderTimes
import app.intake.data.IntakeRepository
import java.time.LocalDate

/**
 * Sets one exact alarm per scheduled medicine time. Each alarm, when it fires, shows the
 * reminder and calls [scheduleAll] again, which sets the next day's alarm.
 */
object ReminderScheduler {
    private const val SNOOZE_MINUTES = 10L

    suspend fun scheduleAll(context: Context, repo: IntakeRepository) {
        // Start a minute ahead so an alarm that just fired isn't set again for the same moment.
        val now = System.currentTimeMillis() + 60_000
        for (s in repo.activeSchedules()) {
            ReminderTimes.parseTimes(s.times).forEachIndexed { index, time ->
                val at = ReminderTimes.nextOccurrence(
                    time, s.daysMask, now,
                    start = runCatching { LocalDate.parse(s.startDate) }.getOrNull(),
                    end = s.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                )
                val pi = pending(context, (s.id * 100 + index).toInt(), ReminderReceiver.ACTION_FIRE, s.id, at ?: 0)
                if (at == null) alarmManager(context).cancel(pi) else setExact(context, at, pi)
            }
        }
    }

    fun snooze(context: Context, scheduleId: Long, scheduledAt: Long) {
        val at = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000
        setExact(context, at, pending(context, (scheduleId * 100 + 50).toInt(), ReminderReceiver.ACTION_FIRE, scheduleId, scheduledAt))
    }

    /** Reminds to eat once the no-food window after a medicine (Thyronorm) has passed. */
    fun scheduleBreakfastNudge(context: Context, itemId: Long, atMillis: Long) {
        val intent = ReminderReceiver.nudgeIntent(context, itemId, atMillis)
        val pi = PendingIntent.getBroadcast(context, NUDGE_REQUEST, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setExact(context, atMillis, pi)
    }

    private fun pending(context: Context, requestCode: Int, action: String, scheduleId: Long, scheduledAt: Long) =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            ReminderReceiver.intent(context, action, scheduleId, scheduledAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun setExact(context: Context, atMillis: Long, pi: PendingIntent) {
        val am = alarmManager(context)
        if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        } else {
            // Without exact-alarm access the reminder may arrive a few minutes late.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }

    private fun alarmManager(context: Context) = context.getSystemService(AlarmManager::class.java)

    private const val NUDGE_REQUEST = 999_001
}
