package app.intake.reminders

import android.content.Context
import app.intake.core.ReminderTimes
import app.intake.data.DoseItem
import app.intake.data.IntakeRepository

/** What happens when a dose is marked taken, from the Medicines tab or a notification. */
object DoseActions {
    suspend fun taken(context: Context, repo: IntakeRepository, dose: DoseItem, takenAt: Long = System.currentTimeMillis()): List<String> {
        val warnings = repo.markTaken(dose, takenAt)
        Notifications.cancel(context, Notifications.doseNotificationId(dose.schedule.id, dose.scheduledAt))

        repo.foodGapAfter(dose.item.id)?.let { gap ->
            val at = takenAt + gap * 60_000L
            if (at > System.currentTimeMillis()) ReminderScheduler.scheduleBreakfastNudge(context, dose.item.id, at)
        }

        val updated = repo.schedule(dose.schedule.id)
        val pills = updated?.pillCount
        val days = updated?.let { ReminderTimes.daysLeft(it.pillCount, it.dose, ReminderTimes.parseTimes(it.times).size) }
        if (pills != null && days != null && days <= updated.refillAlertDays) {
            Notifications.showRefill(context, dose, pills, days)
        }
        return warnings
    }

    suspend fun skipped(context: Context, repo: IntakeRepository, dose: DoseItem) {
        repo.markSkipped(dose)
        Notifications.cancel(context, Notifications.doseNotificationId(dose.schedule.id, dose.scheduledAt))
    }
}
