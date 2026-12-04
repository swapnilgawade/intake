package app.intake.core

import java.time.LocalTime

enum class MealSlot(val label: String) {
    BREAKFAST("Breakfast"),
    LUNCH("Lunch"),
    SNACKS("Snacks"),
    DINNER("Dinner"),
    OTHER("Other");

    companion object {
        /** A sensible default slot for something logged at [time] local time. */
        fun forTime(time: LocalTime): MealSlot = when (time.hour) {
            in 5..10 -> BREAKFAST
            in 11..14 -> LUNCH
            in 15..18 -> SNACKS
            in 19..23 -> DINNER
            else -> OTHER
        }
    }
}
