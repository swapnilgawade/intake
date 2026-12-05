package app.intake.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.intake.R
import app.intake.core.formatQuantity
import app.intake.data.DoseItem
import app.intake.ui.MainActivity

object Notifications {
    const val CHANNEL_MEDICINES = "medicines"
    const val CHANNEL_NUDGES = "nudges"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MEDICINES, "Medicine reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders to take scheduled medicines and supplements"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NUDGES, "Meal and refill nudges", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Breakfast after Thyronorm, and refill alerts"
            }
        )
    }

    fun doseNotificationId(scheduleId: Long, scheduledAt: Long): Int =
        (scheduleId * 31 + scheduledAt / 60_000).toInt() and 0x0FFFFFFF

    fun showDose(context: Context, dose: DoseItem) {
        val id = doseNotificationId(dose.schedule.id, dose.scheduledAt)
        fun action(action: String, code: Int) = PendingIntent.getBroadcast(
            context,
            id * 4 + code,
            ReminderReceiver.intent(context, action, dose.schedule.id, dose.scheduledAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val strength = dose.item.strength?.let { " $it" } ?: ""
        val amount = "${formatQuantity(dose.schedule.dose)} ${dose.schedule.form.display(dose.schedule.dose)}"
        val notification = NotificationCompat.Builder(context, CHANNEL_MEDICINES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Time for ${dose.item.name}$strength")
            .setContentText("$amount · ${dose.schedule.foodRelation.label}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull("$amount · ${dose.schedule.foodRelation.label}", dose.item.note).joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .addAction(0, "Taken", action(ReminderReceiver.ACTION_TAKEN, 1))
            .addAction(0, "Snooze 10 min", action(ReminderReceiver.ACTION_SNOOZE, 2))
            .addAction(0, "Skip", action(ReminderReceiver.ACTION_SKIP, 3))
            .build()
        notify(context, id, notification)
    }

    fun showBreakfastNudge(context: Context, medicineName: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_NUDGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("You can have breakfast now")
            .setContentText("It's been 30 minutes since $medicineName. Log breakfast when you eat.")
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        notify(context, NUDGE_ID, notification)
    }

    fun showRefill(context: Context, dose: DoseItem, pillsLeft: Int, daysLeft: Int) {
        val notification = NotificationCompat.Builder(context, CHANNEL_NUDGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Refill ${dose.item.name} soon")
            .setContentText("$pillsLeft left, about $daysLeft days.")
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        notify(context, REFILL_BASE_ID + dose.schedule.id.toInt(), notification)
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    private fun notify(context: Context, id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private const val NUDGE_ID = 0x10000001
    private const val REFILL_BASE_ID = 0x10001000
}
