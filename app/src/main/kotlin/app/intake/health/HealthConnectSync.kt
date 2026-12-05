package app.intake.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.intake.core.LocalDay
import app.intake.data.BodyDao
import app.intake.data.BodyMeasurementEntity
import app.intake.data.MeasurementSource
import app.intake.data.MeasurementType
import java.time.Instant
import java.time.LocalDate
import kotlin.reflect.KClass

/**
 * Reads body data that Samsung Health shares with Health Connect: weight, body fat, BMR,
 * height, blood pressure, steps and exercise calories. Skeletal muscle mass is not shared
 * there, so it comes from manual entry (or the Samsung Health Data SDK later).
 * Health Connect only serves apps in the foreground, so this runs when the app opens.
 */
class HealthConnectSync(private val context: Context, private val body: BodyDao) {

    sealed interface Result {
        data class Synced(val readings: Int) : Result
        data object NotAvailable : Result
        data object NeedsUpdate : Result
        data object NoPermission : Result
        data class Failed(val message: String) : Result
    }

    val permissions: Set<String> = setOf(
        WeightRecord::class, BodyFatRecord::class, BasalMetabolicRateRecord::class, HeightRecord::class,
        BloodPressureRecord::class, StepsRecord::class, ActiveCaloriesBurnedRecord::class, TotalCaloriesBurnedRecord::class,
    ).map { HealthPermission.getReadPermission(it) }.toSet()

    fun sdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    val isAvailable: Boolean get() = sdkStatus() == HealthConnectClient.SDK_AVAILABLE

    suspend fun grantedPermissions(): Set<String> =
        if (!isAvailable) emptySet() else HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    suspend fun sync(days: Long = 30): Result {
        when (sdkStatus()) {
            HealthConnectClient.SDK_UNAVAILABLE -> return Result.NotAvailable
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> return Result.NeedsUpdate
        }
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.isEmpty()) return Result.NoPermission
            fun can(type: KClass<out Record>) = HealthPermission.getReadPermission(type) in granted

            val end = Instant.now()
            val start = end.minusSeconds(days * 24 * 3600)
            val range = TimeRangeFilter.between(start, end)
            val readings = mutableListOf<BodyMeasurementEntity>()
            fun add(type: MeasurementType, at: Instant, value: Double, id: String) {
                readings += BodyMeasurementEntity(
                    measuredAt = at.toEpochMilli(), type = type, value = value,
                    source = MeasurementSource.HEALTH_CONNECT, externalId = "$id:${type.name}",
                )
            }

            if (can(WeightRecord::class)) readAll(client, WeightRecord::class, range).forEach {
                add(MeasurementType.WEIGHT, it.time, it.weight.inKilograms, it.metadata.id)
            }
            if (can(BodyFatRecord::class)) readAll(client, BodyFatRecord::class, range).forEach {
                add(MeasurementType.BODY_FAT_PCT, it.time, it.percentage.value, it.metadata.id)
            }
            if (can(BasalMetabolicRateRecord::class)) readAll(client, BasalMetabolicRateRecord::class, range).forEach {
                add(MeasurementType.BMR, it.time, it.basalMetabolicRate.inKilocaloriesPerDay, it.metadata.id)
            }
            if (can(HeightRecord::class)) readAll(client, HeightRecord::class, range).forEach {
                add(MeasurementType.HEIGHT_CM, it.time, it.height.inMeters * 100, it.metadata.id)
            }
            if (can(BloodPressureRecord::class)) readAll(client, BloodPressureRecord::class, range).forEach {
                add(MeasurementType.BP_SYSTOLIC, it.time, it.systolic.inMillimetersOfMercury, it.metadata.id)
                add(MeasurementType.BP_DIASTOLIC, it.time, it.diastolic.inMillimetersOfMercury, it.metadata.id)
            }
            body.insertIgnore(readings)

            // Daily totals for the last week, replaced on each sync.
            val daily = mutableListOf<BodyMeasurementEntity>()
            val zone = LocalDay.DEFAULT_ZONE
            val today = LocalDate.now(zone)
            for (offset in 0L..6L) {
                val date = today.minusDays(offset)
                val from = date.atStartOfDay(zone).toInstant()
                val to = minOf(date.plusDays(1).atStartOfDay(zone).toInstant(), end)
                if (!to.isAfter(from)) continue
                val dayRange = TimeRangeFilter.between(from, to)
                val noon = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                if (can(StepsRecord::class)) {
                    val steps = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), dayRange))[StepsRecord.COUNT_TOTAL]
                    if (steps != null) daily += dailyTotal(MeasurementType.STEPS, noon, steps.toDouble(), date)
                }
                var kcal: Double? = null
                if (can(ActiveCaloriesBurnedRecord::class)) {
                    kcal = client.aggregate(AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), dayRange))[
                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
                    ]?.inKilocalories
                }
                if ((kcal == null || kcal == 0.0) && can(TotalCaloriesBurnedRecord::class)) {
                    // Samsung Health shares exercise calories as total calories per workout.
                    kcal = client.aggregate(
                        AggregateRequest(
                            metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                            timeRangeFilter = dayRange,
                            dataOriginFilter = setOf(DataOrigin(SAMSUNG_HEALTH)),
                        )
                    )[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
                }
                if (kcal != null) daily += dailyTotal(MeasurementType.ACTIVE_KCAL, noon, kcal, date)
            }
            body.upsert(daily)
            Result.Synced(readings.size)
        } catch (e: SecurityException) {
            Result.NoPermission
        } catch (e: Exception) {
            Result.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun dailyTotal(type: MeasurementType, at: Long, value: Double, date: LocalDate) = BodyMeasurementEntity(
        measuredAt = at, type = type, value = value, source = MeasurementSource.HEALTH_CONNECT, externalId = "${type.name}:$date",
    )

    private suspend fun <T : Record> readAll(client: HealthConnectClient, type: KClass<T>, range: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val response = client.readRecords(ReadRecordsRequest(recordType = type, timeRangeFilter = range, pageToken = token))
            out += response.records
            token = response.pageToken
        } while (token != null)
        return out
    }

    companion object {
        const val SAMSUNG_HEALTH = "com.sec.android.app.shealth"
    }
}
