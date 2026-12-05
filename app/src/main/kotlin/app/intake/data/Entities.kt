package app.intake.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.intake.core.DataSource
import app.intake.core.FoodRelation
import app.intake.core.ItemKind
import app.intake.core.MealSlot
import app.intake.core.PortionUnit

// Room stores enums by name, so renaming an enum constant needs a migration.

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val sex: String,
    val birthDate: String?,
    val heightCm: Double,
    val dietType: String,
    val goal: String,
    val timezone: String,
)

/**
 * One shared catalogue for food, drink, supplements and medicine.
 * For SUPPLEMENT and MEDICINE items, nutrient amounts are per one tablet and the tablet
 * portion weighs a nominal 100 "g", so the same per-100 g maths works for doses.
 */
@Entity(
    tableName = "item",
    indices = [Index("kind"), Index(value = ["source", "sourceRef"], unique = true)],
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: ItemKind,
    val name: String,
    /** Alternate names, separated by '|'. */
    val aliases: String = "",
    val brand: String? = null,
    val barcode: String? = null,
    val source: DataSource,
    val sourceRef: String? = null,
    val isPlainWater: Boolean = false,
    val strength: String? = null,
    val raisesPotassium: Boolean = false,
    val cookedYieldG: Double? = null,
    val note: String? = null,
    val archived: Boolean = false,
) {
    fun aliasList(): List<String> = if (aliases.isBlank()) emptyList() else aliases.split('|')
}

@Entity(
    tableName = "nutrient_value",
    primaryKeys = ["itemId", "nutrientCode"],
    foreignKeys = [ForeignKey(ItemEntity::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
)
data class NutrientValueEntity(
    val itemId: Long,
    val nutrientCode: String,
    val amountPer100g: Double,
)

@Entity(
    tableName = "portion_unit",
    indices = [Index("itemId")],
    foreignKeys = [ForeignKey(ItemEntity::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
)
data class PortionUnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val unit: PortionUnit,
    val label: String,
    val gramsPerUnit: Double,
    val userCalibrated: Boolean = false,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "recipe_ingredient",
    primaryKeys = ["recipeItemId", "ingredientItemId"],
    indices = [Index("ingredientItemId")],
    foreignKeys = [
        ForeignKey(ItemEntity::class, ["id"], ["recipeItemId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ItemEntity::class, ["id"], ["ingredientItemId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class RecipeIngredientEntity(
    val recipeItemId: Long,
    val ingredientItemId: Long,
    val grams: Double,
)

enum class InputMethod { SEARCH, RECENT, QUICK_ADD, TEXT, VOICE, PHOTO, BARCODE, REMINDER }

@Entity(
    tableName = "intake_entry",
    indices = [Index("consumedAt"), Index("itemId")],
    foreignKeys = [ForeignKey(ItemEntity::class, ["id"], ["itemId"], onDelete = ForeignKey.RESTRICT)],
)
data class IntakeEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val quantity: Double,
    val unit: PortionUnit,
    val unitLabel: String,
    val gramsResolved: Double,
    /** UTC epoch milliseconds. */
    val consumedAt: Long,
    val zoneId: String,
    val mealSlot: MealSlot,
    val inputMethod: InputMethod,
    val note: String? = null,
)

@Entity(
    tableName = "rating",
    indices = [Index("itemId"), Index("intakeEntryId")],
    foreignKeys = [ForeignKey(IntakeEntryEntity::class, ["id"], ["intakeEntryId"], onDelete = ForeignKey.CASCADE)],
)
data class RatingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val intakeEntryId: Long,
    val itemId: Long,
    /** 1 (disliked) to 5 (loved). */
    val score: Int,
    /** Tags such as "too salty", separated by '|'. */
    val tags: String = "",
    val createdAt: Long,
)

@Entity(
    tableName = "medication_schedule",
    indices = [Index("itemId")],
    foreignKeys = [ForeignKey(ItemEntity::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
)
data class MedicationScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val dose: Double,
    val form: PortionUnit,
    /** Local times as "HH:mm", comma separated. */
    val times: String,
    /** Bit 0 = Monday ... bit 6 = Sunday. 127 = every day. */
    val daysMask: Int = 127,
    val foodRelation: FoodRelation,
    val pillCount: Int? = null,
    val refillAlertDays: Int = 7,
    val startDate: String,
    val endDate: String? = null,
    val active: Boolean = true,
)

enum class DoseStatus { TAKEN, SKIPPED, MISSED }

@Entity(
    tableName = "dose_event",
    indices = [Index(value = ["scheduleId", "scheduledAt"], unique = true), Index("intakeEntryId")],
    foreignKeys = [ForeignKey(MedicationScheduleEntity::class, ["id"], ["scheduleId"], onDelete = ForeignKey.CASCADE)],
)
data class DoseEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long,
    val scheduledAt: Long,
    val status: DoseStatus,
    val takenAt: Long? = null,
    val intakeEntryId: Long? = null,
)

/** "Keep [subjectItemId] [minMinutes] away from [targetItemId]", where a null target means any food. */
@Entity(tableName = "spacing_rule")
data class SpacingRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectItemId: Long,
    val targetItemId: Long?,
    val minMinutes: Int,
    val onlyAfter: Boolean,
    val reason: String,
)

enum class MeasurementType { WEIGHT, BODY_FAT_PCT, SKELETAL_MUSCLE_KG, BODY_WATER, BMR, BP_SYSTOLIC, BP_DIASTOLIC, PULSE, ACTIVE_KCAL, STEPS, HEIGHT_CM }
enum class MeasurementSource { SAMSUNG_SDK, HEALTH_CONNECT, MANUAL }

@Entity(
    tableName = "body_measurement",
    indices = [Index("type", "measuredAt"), Index(value = ["source", "externalId"], unique = true)],
)
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val measuredAt: Long,
    val type: MeasurementType,
    val value: Double,
    val source: MeasurementSource,
    val externalId: String? = null,
)

enum class TargetKind { MIN, MAX, RANGE }

@Entity(tableName = "daily_target", primaryKeys = ["date", "nutrientCode"])
data class DailyTargetEntity(
    /** Local date, ISO format. */
    val date: String,
    val nutrientCode: String,
    val target: Double,
    val kind: TargetKind,
    val basis: String,
    val overridden: Boolean = false,
)
