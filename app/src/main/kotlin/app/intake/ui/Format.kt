package app.intake.ui

import app.intake.core.LocalDay
import app.intake.core.Nutrient
import app.intake.core.NutrientTotals
import app.intake.core.formatQuantity
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a")

fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(LocalDay.DEFAULT_ZONE).format(timeFormat)

fun formatQty(q: Double, label: String): String = "${formatQuantity(q)} $label"

/** "320", or "≈320" when some entries had no value for this nutrient. "?" when nothing is known. */
fun formatNutrient(totals: NutrientTotals, n: Nutrient): String {
    val v = totals[n] ?: return "?"
    val shown = if (v >= 10) v.roundToInt().toString() else formatQuantity((v * 10).roundToInt() / 10.0)
    return (if (totals.isPartial(n)) "≈" else "") + shown
}

private val dayLabelFormat = DateTimeFormatter.ofPattern("EEE, d MMM")

/** "Today", "Yesterday" or "Mon, 7 Dec". */
fun formatDay(date: java.time.LocalDate): String {
    val today = java.time.LocalDate.now(LocalDay.DEFAULT_ZONE)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(dayLabelFormat)
    }
}

fun formatDay(epochMillis: Long): String = formatDay(LocalDay.dateOf(epochMillis))
