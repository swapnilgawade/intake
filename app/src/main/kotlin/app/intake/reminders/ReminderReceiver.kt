package app.intake.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.intake.IntakeApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Handles alarms and the Taken / Snooze / Skip buttons on reminder notifications. */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as IntakeApplication
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.awaitSeeded()
                val repo = app.repository
                when (intent.action) {
                    ACTION_NUDGE -> {
                        val itemId = intent.getLongExtra(EXTRA_ITEM_ID, -1)
                        val at = intent.getLongExtra(EXTRA_AT, 0)
                        val item = repo.item(itemId)
                        val gap = repo.foodGapAfter(itemId) ?: 30
                        // Skip the nudge if breakfast has already been logged.
                        if (item != null && !repo.hasFoodBetween(at - gap * 60_000L, System.currentTimeMillis())) {
                            Notifications.showBreakfastNudge(context, item.name)
                        }
                    }
                    else -> {
                        val scheduleId = intent.getLongExtra(EXTRA_SCHEDULE_ID, -1)
                        val scheduledAt = intent.getLongExtra(EXTRA_AT, 0)
                        val dose = repo.doseFor(scheduleId, scheduledAt)
                        when (intent.action) {
                            ACTION_FIRE -> {
                                if (dose != null && dose.event == null) Notifications.showDose(context, dose)
                                ReminderScheduler.scheduleAll(context, repo)
                            }
                            ACTION_TAKEN -> if (dose != null && dose.event == null) DoseActions.taken(context, repo, dose)
                            ACTION_SKIP -> if (dose != null && dose.event == null) DoseActions.skipped(context, repo, dose)
                            ACTION_SNOOZE -> {
                                Notifications.cancel(context, Notifications.doseNotificationId(scheduleId, scheduledAt))
                                ReminderScheduler.snooze(context, scheduleId, scheduledAt)
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "app.intake.reminder.FIRE"
        const val ACTION_TAKEN = "app.intake.reminder.TAKEN"
        const val ACTION_SKIP = "app.intake.reminder.SKIP"
        const val ACTION_SNOOZE = "app.intake.reminder.SNOOZE"
        const val ACTION_NUDGE = "app.intake.reminder.NUDGE"
        private const val EXTRA_SCHEDULE_ID = "schedule_id"
        private const val EXTRA_ITEM_ID = "item_id"
        private const val EXTRA_AT = "at"

        fun intent(context: Context, action: String, scheduleId: Long, scheduledAt: Long): Intent =
            Intent(context, ReminderReceiver::class.java).setAction(action)
                .putExtra(EXTRA_SCHEDULE_ID, scheduleId)
                .putExtra(EXTRA_AT, scheduledAt)

        fun nudgeIntent(context: Context, itemId: Long, atMillis: Long): Intent =
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_NUDGE)
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_AT, atMillis)
    }
}

/** Alarms are cleared on reboot or app update, so set them again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as IntakeApplication
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.awaitSeeded()
                ReminderScheduler.scheduleAll(context, app.repository)
            } finally {
                pending.finish()
            }
        }
    }
}
