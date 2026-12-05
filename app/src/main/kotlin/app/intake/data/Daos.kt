package app.intake.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.intake.core.ItemKind
import app.intake.core.MealSlot
import app.intake.core.PortionUnit
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Insert
    suspend fun insert(item: ItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNutrients(values: List<NutrientValueEntity>)

    @Insert
    suspend fun insertPortions(portions: List<PortionUnitEntity>)

    @Update
    suspend fun updatePortion(portion: PortionUnitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: UserProfileEntity)

    @Query("SELECT COUNT(*) FROM item WHERE source = :source")
    suspend fun countBySource(source: String): Int

    @Query("SELECT * FROM item WHERE id = :id")
    suspend fun get(id: Long): ItemEntity?

    @Query("SELECT * FROM item WHERE kind IN ('FOOD', 'DRINK') AND archived = 0")
    fun loggable(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM item WHERE source = :source AND sourceRef = :ref LIMIT 1")
    suspend fun findBySourceRef(source: String, ref: String): ItemEntity?

    @Query("SELECT * FROM item WHERE kind = :kind AND name = :name LIMIT 1")
    suspend fun findByName(kind: String, name: String): ItemEntity?

    @Query("SELECT * FROM nutrient_value WHERE itemId = :itemId")
    suspend fun nutrients(itemId: Long): List<NutrientValueEntity>

    @Query("SELECT * FROM nutrient_value WHERE itemId IN (:itemIds)")
    suspend fun nutrientsFor(itemIds: List<Long>): List<NutrientValueEntity>

    @Query("SELECT * FROM portion_unit WHERE itemId = :itemId ORDER BY sortOrder")
    suspend fun portions(itemId: Long): List<PortionUnitEntity>

    @Query("SELECT * FROM nutrient_value")
    suspend fun allNutrients(): List<NutrientValueEntity>

    @Query("SELECT * FROM portion_unit ORDER BY itemId, sortOrder")
    suspend fun allPortions(): List<PortionUnitEntity>

    @Query("SELECT * FROM item WHERE kind IN ('FOOD', 'DRINK') AND archived = 0")
    suspend fun loggableOnce(): List<ItemEntity>

    @Query("SELECT DISTINCT itemId FROM intake_entry WHERE consumedAt >= :fromMillis")
    suspend fun loggedSince(fromMillis: Long): List<Long>

    /** Items logged most recently first, for the recents list. */
    @Query(
        """SELECT i.* FROM item i JOIN intake_entry e ON e.itemId = i.id
           WHERE i.kind IN ('FOOD', 'DRINK')
           GROUP BY i.id ORDER BY MAX(e.consumedAt) DESC LIMIT :limit"""
    )
    fun recent(limit: Int = 20): Flow<List<ItemEntity>>
}

/** An intake entry with the item fields the timeline needs. */
data class EntryRow(
    val id: Long,
    val itemId: Long,
    val name: String,
    val kind: ItemKind,
    val isPlainWater: Boolean,
    val quantity: Double,
    val unit: PortionUnit,
    val unitLabel: String,
    val gramsResolved: Double,
    val consumedAt: Long,
    val mealSlot: MealSlot,
    /** Latest rating for this entry, 1 to 5, if any. */
    val ratingScore: Int? = null,
)

@Dao
interface IntakeDao {
    @Insert
    suspend fun insert(entry: IntakeEntryEntity): Long

    @Query("SELECT * FROM intake_entry WHERE id = :id")
    suspend fun get(id: Long): IntakeEntryEntity?

    @Update
    suspend fun update(entry: IntakeEntryEntity)

    @Query("DELETE FROM intake_entry WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        """SELECT e.id, e.itemId, i.name, i.kind, i.isPlainWater, e.quantity, e.unit, e.unitLabel,
                  e.gramsResolved, e.consumedAt, e.mealSlot,
                  (SELECT r.score FROM rating r WHERE r.intakeEntryId = e.id ORDER BY r.createdAt DESC LIMIT 1) AS ratingScore
           FROM intake_entry e JOIN item i ON i.id = e.itemId
           WHERE e.consumedAt >= :fromMillis AND e.consumedAt < :toMillis
           ORDER BY e.consumedAt"""
    )
    fun between(fromMillis: Long, toMillis: Long): Flow<List<EntryRow>>

    @Query(
        """SELECT e.id, e.itemId, i.name, i.kind, i.isPlainWater, e.quantity, e.unit, e.unitLabel,
                  e.gramsResolved, e.consumedAt, e.mealSlot,
                  (SELECT r.score FROM rating r WHERE r.intakeEntryId = e.id ORDER BY r.createdAt DESC LIMIT 1) AS ratingScore
           FROM intake_entry e JOIN item i ON i.id = e.itemId
           WHERE e.consumedAt >= :fromMillis AND e.consumedAt < :toMillis"""
    )
    suspend fun betweenOnce(fromMillis: Long, toMillis: Long): List<EntryRow>
}

@Dao
interface MedicationDao {
    @Insert
    suspend fun insertSchedule(schedule: MedicationScheduleEntity): Long

    @Update
    suspend fun updateSchedule(schedule: MedicationScheduleEntity)

    @Query("SELECT * FROM medication_schedule WHERE id = :id")
    suspend fun schedule(id: Long): MedicationScheduleEntity?

    @Query("SELECT * FROM medication_schedule WHERE active = 1")
    fun activeSchedules(): Flow<List<MedicationScheduleEntity>>

    @Query("SELECT * FROM medication_schedule WHERE active = 1")
    suspend fun activeSchedulesOnce(): List<MedicationScheduleEntity>

    @Query("SELECT * FROM dose_event WHERE scheduledAt >= :fromMillis AND scheduledAt < :toMillis")
    fun eventsBetween(fromMillis: Long, toMillis: Long): Flow<List<DoseEventEntity>>

    @Query("SELECT * FROM dose_event WHERE scheduleId = :scheduleId AND scheduledAt = :scheduledAt")
    suspend fun event(scheduleId: Long, scheduledAt: Long): DoseEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvent(event: DoseEventEntity): Long

    @Query("DELETE FROM dose_event WHERE id = :id")
    suspend fun deleteEvent(id: Long)

    @Insert
    suspend fun insertSpacingRule(rule: SpacingRuleEntity): Long

    @Query("SELECT * FROM spacing_rule")
    suspend fun spacingRules(): List<SpacingRuleEntity>

    @Query(
        """SELECT COUNT(*) FROM medication_schedule s JOIN item i ON i.id = s.itemId
           WHERE s.active = 1 AND i.raisesPotassium = 1"""
    )
    suspend fun potassiumRaisingCount(): Int
}

@Dao
interface BodyDao {
    /** Synced readings are skipped if already stored (same source and external id). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(readings: List<BodyMeasurementEntity>)

    /** Daily totals (steps, exercise kcal) are replaced as the day goes on. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(readings: List<BodyMeasurementEntity>)

    @Insert
    suspend fun insert(reading: BodyMeasurementEntity): Long

    @Query("DELETE FROM body_measurement WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM body_measurement WHERE type IN (:types) AND measuredAt >= :fromMillis ORDER BY measuredAt")
    fun since(types: List<String>, fromMillis: Long): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurement WHERE type NOT IN ('STEPS', 'ACTIVE_KCAL') ORDER BY measuredAt DESC LIMIT :limit")
    fun recentReadings(limit: Int = 30): Flow<List<BodyMeasurementEntity>>
}

@Dao
interface RatingDao {
    @Insert
    suspend fun insert(rating: RatingEntity): Long

    @Query("DELETE FROM rating WHERE intakeEntryId = :entryId")
    suspend fun deleteForEntry(entryId: Long)

    @Query("SELECT * FROM rating WHERE intakeEntryId = :entryId ORDER BY createdAt DESC LIMIT 1")
    suspend fun forEntry(entryId: Long): RatingEntity?

    @Query("SELECT * FROM rating")
    suspend fun all(): List<RatingEntity>
}
