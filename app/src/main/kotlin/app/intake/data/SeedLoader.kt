package app.intake.data

import android.content.Context
import androidx.room.withTransaction
import app.intake.core.DataSource
import app.intake.core.DefaultRoutine
import app.intake.core.ItemKind
import app.intake.core.LocalDay
import app.intake.core.Nutrient
import app.intake.core.PortionUnit
import app.intake.core.SeedParser
import app.intake.core.SpacingTarget
import java.time.LocalDate

/**
 * Fills an empty database on first launch: the INDB food catalogue from assets, plain
 * water, Swapnil's profile, and the default medicine routine with its spacing rule.
 * Each part checks whether it already exists, so running it again is harmless.
 */
class SeedLoader(private val context: Context, private val db: IntakeDatabase) {

    suspend fun seedIfNeeded() {
        val items = db.items()
        if (items.countBySource(DataSource.INDB.name) == 0) seedFoods()
        if (items.findByName(ItemKind.DRINK.name, WATER_NAME) == null) seedWater()
        if (items.findByName(ItemKind.MEDICINE.name, DefaultRoutine.THYRONORM.name) == null) seedRoutine()
    }

    private suspend fun seedFoods() {
        val text = context.assets.open("seed/foods.json").bufferedReader().use { it.readText() }
        val seed = SeedParser.parse(text)
        db.withTransaction {
            for (food in seed.foods) {
                val id = db.items().insert(
                    ItemEntity(
                        kind = food.kind,
                        name = food.name,
                        aliases = food.aliases.joinToString("|"),
                        source = food.source,
                        sourceRef = food.code,
                    )
                )
                db.items().insertNutrients(
                    food.nutrients().map { (n, v) -> NutrientValueEntity(id, n.code, v) }
                )
                db.items().insertPortions(
                    food.toPortions().mapIndexed { i, p ->
                        PortionUnitEntity(itemId = id, unit = p.unit, label = p.label, gramsPerUnit = p.gramsPerUnit, sortOrder = i)
                    }
                )
            }
        }
    }

    private suspend fun seedWater() {
        db.withTransaction {
            val id = db.items().insert(
                ItemEntity(kind = ItemKind.DRINK, name = WATER_NAME, aliases = "Paani|Pani", source = DataSource.CUSTOM, isPlainWater = true)
            )
            db.items().insertNutrients(
                listOf(
                    NutrientValueEntity(id, Nutrient.ENERGY.code, 0.0),
                    NutrientValueEntity(id, Nutrient.WATER.code, 100.0),
                    NutrientValueEntity(id, Nutrient.SODIUM.code, 0.0),
                )
            )
            db.items().insertPortions(
                listOf(
                    PortionUnitEntity(itemId = id, unit = PortionUnit.GLASS, label = "glass", gramsPerUnit = 250.0, sortOrder = 0),
                    PortionUnitEntity(itemId = id, unit = PortionUnit.ML, label = "ml", gramsPerUnit = 1.0, sortOrder = 1),
                )
            )
        }
    }

    private suspend fun seedRoutine() {
        val today = LocalDate.now(LocalDay.DEFAULT_ZONE).toString()
        db.withTransaction {
            var thyronormId = 0L
            for (m in DefaultRoutine.ALL) {
                val id = db.items().insert(
                    ItemEntity(
                        kind = m.kind,
                        name = m.name,
                        source = DataSource.CUSTOM,
                        strength = m.strength.ifBlank { null },
                        raisesPotassium = m.raisesPotassium,
                        note = m.note,
                    )
                )
                if (m == DefaultRoutine.THYRONORM) thyronormId = id
                // One tablet weighs a nominal 100 "g" so per-tablet nutrients use the per-100 g maths.
                db.items().insertPortions(
                    listOf(PortionUnitEntity(itemId = id, unit = m.form, label = m.form.label, gramsPerUnit = 100.0))
                )
                db.medication().insertSchedule(
                    MedicationScheduleEntity(
                        itemId = id,
                        dose = m.dose,
                        form = m.form,
                        times = m.times.joinToString(",") { String.format(java.util.Locale.ROOT, "%02d:%02d", it.hour, it.minute) },
                        foodRelation = m.foodRelation,
                        startDate = today,
                    )
                )
            }
            for (rule in DefaultRoutine.spacingRules(thyronormId)) {
                db.medication().insertSpacingRule(
                    SpacingRuleEntity(
                        subjectItemId = rule.subjectItemId,
                        targetItemId = (rule.target as? SpacingTarget.Item)?.itemId,
                        minMinutes = rule.minMinutes,
                        onlyAfter = rule.onlyAfter,
                        reason = rule.reason,
                    )
                )
            }
            db.items().insertProfile(
                UserProfileEntity(
                    name = "Swapnil",
                    sex = "unspecified",  // set in the profile screen (next milestone)
                    birthDate = null,
                    heightCm = 167.6,
                    dietType = "non-veg",
                    goal = "lose fat, keep muscle, lower blood pressure",
                    timezone = LocalDay.DEFAULT_ZONE.id,
                )
            )
        }
    }

    companion object {
        const val WATER_NAME = "Water"
    }
}
