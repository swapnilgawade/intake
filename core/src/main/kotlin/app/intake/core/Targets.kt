package app.intake.core

import kotlin.math.max
import kotlin.math.roundToInt

/** A dated body reading, independent of where it came from. */
data class Reading(val atMillis: Long, val value: Double)

object BodyStats {
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** Mean of readings in the [days] before [nowMillis]; null if there are none. */
    fun movingAverage(readings: List<Reading>, nowMillis: Long, days: Int = 7): Double? {
        val from = nowMillis - days * DAY_MS
        val window = readings.filter { it.atMillis in from..nowMillis }
        return if (window.isEmpty()) null else window.sumOf { it.value } / window.size
    }

    /**
     * Change over the last 4 weeks: mean of the newest 7 days minus mean of the oldest 7 days
     * of the 28-day window. Null without readings at both ends.
     */
    fun fourWeekChange(readings: List<Reading>, nowMillis: Long): Double? {
        val recent = movingAverage(readings, nowMillis, 7) ?: return null
        val oldEnd = nowMillis - 21 * DAY_MS
        val old = readings.filter { it.atMillis in (oldEnd - 7 * DAY_MS)..oldEnd }
        if (old.isEmpty()) return null
        return recent - old.sumOf { it.value } / old.size
    }

    /** The spec's flag: skeletal muscle down more than 0.5 kg over 4 weeks while weight also fell. */
    fun muscleLossWarning(muscleKg: List<Reading>, weightKg: List<Reading>, nowMillis: Long): Boolean {
        val muscle = fourWeekChange(muscleKg, nowMillis) ?: return false
        val weight = fourWeekChange(weightKg, nowMillis) ?: return false
        return muscle < -0.5 && weight < 0
    }
}

/** Daily targets with a one-line reason the dashboard can show. */
data class DailyTargets(
    val energyKcal: Double,
    val proteinG: Double,
    val fibreG: Double,
    val waterMl: Double,
    val sodiumCapMg: Double = 2000.0,
    val sodiumAimMg: Double = 1500.0,
    val basis: String,
    val fromBodyData: Boolean,
) {
    fun forNutrient(n: Nutrient): ProvisionalTargets.Target? = when (n) {
        Nutrient.ENERGY -> ProvisionalTargets.Target(n, energyKcal, isLimit = true)
        Nutrient.PROTEIN -> ProvisionalTargets.Target(n, proteinG, isLimit = false)
        Nutrient.FIBRE -> ProvisionalTargets.Target(n, fibreG, isLimit = false)
        Nutrient.WATER -> ProvisionalTargets.Target(n, waterMl, isLimit = false)
        Nutrient.SODIUM -> ProvisionalTargets.Target(n, sodiumCapMg, isLimit = true, aim = sodiumAimMg)
        else -> null
    }
}

/**
 * Targets from the spec: Katch-McArdle on lean mass when body fat is known, a moderate
 * deficit for fat loss, protein at 2 g per kg of lean mass, never below BMR or 1,500 kcal.
 * These are estimates, not medical advice.
 */
object TargetsEngine {
    const val DEFAULT_ACTIVITY_FACTOR = 1.375
    const val DEFAULT_DEFICIT_KCAL = 500.0
    const val CALORIE_FLOOR = 1500.0

    fun katchMcArdleBmr(leanMassKg: Double): Double = 370 + 21.6 * leanMassKg

    fun compute(
        weightKg: Double?,
        bodyFatPct: Double?,
        activityFactor: Double = DEFAULT_ACTIVITY_FACTOR,
        deficitKcal: Double = DEFAULT_DEFICIT_KCAL,
    ): DailyTargets {
        if (weightKg == null || bodyFatPct == null || bodyFatPct !in 3.0..70.0) {
            val w = weightKg ?: 102.0
            return DailyTargets(
                energyKcal = ProvisionalTargets.ENERGY.amount,
                proteinG = ProvisionalTargets.PROTEIN.amount,
                fibreG = ProvisionalTargets.FIBRE.amount,
                waterMl = 35.0 * w,
                basis = "Provisional until body fat syncs from your watch",
                fromBodyData = false,
            )
        }
        val lean = weightKg * (1 - bodyFatPct / 100)
        val bmr = katchMcArdleBmr(lean)
        val energy = max(max(bmr * activityFactor - deficitKcal, bmr), CALORIE_FLOOR)
        val rounded = (energy / 10).roundToInt() * 10.0
        return DailyTargets(
            energyKcal = rounded,
            proteinG = (2.0 * lean).roundToInt().toDouble(),
            fibreG = (30.0 * rounded / 2000.0).roundToInt().toDouble(),
            waterMl = (35.0 * weightKg / 10).roundToInt() * 10.0,
            basis = "From ${"%.1f".format(java.util.Locale.ROOT, weightKg)} kg at ${bodyFatPct.roundToInt()}% body fat " +
                "(7-day averages), light activity, ${deficitKcal.roundToInt()} kcal deficit",
            fromBodyData = true,
        )
    }
}
