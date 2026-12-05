package app.intake.data

import app.intake.core.BodyStats
import app.intake.core.DailyTargets
import app.intake.core.LocalDay
import app.intake.core.Reading
import app.intake.core.TargetsEngine
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class BpReading(val atMillis: Long, val systolic: Double, val diastolic: Double)

/** Everything the Body tab and the Today dashboard need from body data. */
data class BodySummary(
    val weight: List<Reading>,
    val bodyFat: List<Reading>,
    val muscle: List<Reading>,
    val bp: List<BpReading>,
    val weightAvg: Double?,
    val bodyFatAvg: Double?,
    val muscleAvg: Double?,
    val bmrLatest: Double?,
    val activeKcalToday: Double?,
    val stepsToday: Double?,
    val muscleLossWarning: Boolean,
    val targets: DailyTargets,
) {
    val latestBp: BpReading? get() = bp.lastOrNull()
}

class BodyRepository(db: IntakeDatabase) {
    private val body = db.body()

    fun summary(): Flow<BodySummary> =
        body.since(MeasurementType.entries.map { it.name }, System.currentTimeMillis() - 60 * BodyStats.DAY_MS).map { rows ->
            val now = System.currentTimeMillis()
            fun series(t: MeasurementType) = rows.filter { it.type == t }.map { Reading(it.measuredAt, it.value) }
            val weight = series(MeasurementType.WEIGHT)
            val fat = series(MeasurementType.BODY_FAT_PCT)
            val muscle = series(MeasurementType.SKELETAL_MUSCLE_KG)
            // A single recent reading is better than nothing when there's none this week.
            fun avgOrLatest(r: List<Reading>) =
                BodyStats.movingAverage(r, now) ?: r.lastOrNull { it.atMillis > now - 30 * BodyStats.DAY_MS }?.value
            val weightAvg = avgOrLatest(weight)
            val fatAvg = avgOrLatest(fat)

            // Pair systolic and diastolic readings taken at the same moment.
            val dia = rows.filter { it.type == MeasurementType.BP_DIASTOLIC }.associateBy { it.measuredAt }
            val bp = rows.filter { it.type == MeasurementType.BP_SYSTOLIC }
                .mapNotNull { s -> dia[s.measuredAt]?.let { d -> BpReading(s.measuredAt, s.value, d.value) } }

            val todayBounds = LocalDay.boundsMillis(LocalDate.now(LocalDay.DEFAULT_ZONE))
            fun today(t: MeasurementType) = rows.lastOrNull { it.type == t && it.measuredAt in todayBounds }?.value

            BodySummary(
                weight = weight,
                bodyFat = fat,
                muscle = muscle,
                bp = bp,
                weightAvg = weightAvg,
                bodyFatAvg = fatAvg,
                muscleAvg = avgOrLatest(muscle),
                bmrLatest = rows.lastOrNull { it.type == MeasurementType.BMR }?.value,
                activeKcalToday = today(MeasurementType.ACTIVE_KCAL),
                stepsToday = today(MeasurementType.STEPS),
                muscleLossWarning = BodyStats.muscleLossWarning(muscle, weight, now),
                targets = TargetsEngine.compute(weightAvg, fatAvg),
            )
        }

    fun recentReadings(): Flow<List<BodyMeasurementEntity>> = body.recentReadings()

    suspend fun delete(id: Long) = body.delete(id)

    /** Saves a manual reading; blank values are skipped. Returns how many values were stored. */
    suspend fun addManual(
        atMillis: Long,
        weightKg: Double?,
        bodyFatPct: Double?,
        muscleKg: Double?,
        systolic: Double?,
        diastolic: Double?,
        pulse: Double?,
    ): Int {
        val values = buildList {
            weightKg?.let { add(MeasurementType.WEIGHT to it) }
            bodyFatPct?.let { add(MeasurementType.BODY_FAT_PCT to it) }
            muscleKg?.let { add(MeasurementType.SKELETAL_MUSCLE_KG to it) }
            if (systolic != null && diastolic != null) {
                add(MeasurementType.BP_SYSTOLIC to systolic)
                add(MeasurementType.BP_DIASTOLIC to diastolic)
            }
            pulse?.let { add(MeasurementType.PULSE to it) }
        }
        values.forEach { (type, v) ->
            body.insert(BodyMeasurementEntity(measuredAt = atMillis, type = type, value = v, source = MeasurementSource.MANUAL))
        }
        return values.size
    }
}
