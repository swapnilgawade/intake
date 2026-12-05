package app.intake.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        UserProfileEntity::class,
        ItemEntity::class,
        NutrientValueEntity::class,
        PortionUnitEntity::class,
        RecipeIngredientEntity::class,
        IntakeEntryEntity::class,
        RatingEntity::class,
        MedicationScheduleEntity::class,
        DoseEventEntity::class,
        SpacingRuleEntity::class,
        BodyMeasurementEntity::class,
        DailyTargetEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class IntakeDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun intake(): IntakeDao
    abstract fun medication(): MedicationDao
    abstract fun body(): BodyDao
    abstract fun ratings(): RatingDao

    companion object {
        fun build(context: Context): IntakeDatabase =
            Room.databaseBuilder(context, IntakeDatabase::class.java, "intake.db").build()
    }
}
