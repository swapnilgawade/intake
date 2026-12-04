package app.intake.core

import java.time.LocalTime

enum class FoodRelation(val label: String) {
    EMPTY_STOMACH("Empty stomach"),
    BEFORE_FOOD("Before food"),
    AFTER_FOOD("After food"),
    ANY("With or without food"),
}

/** A medicine or supplement and its daily schedule, before it has a database id. */
data class MedicineTemplate(
    val key: String,
    val name: String,
    val strength: String,
    val kind: ItemKind,
    val form: PortionUnit,
    val dose: Double,
    val times: List<LocalTime>,
    val foodRelation: FoodRelation,
    val raisesPotassium: Boolean = false,
    val note: String? = null,
)

/**
 * Swapnil's routine from the spec. Strength is left for the user to fill in where the
 * spec does not state it; the app never changes doses.
 */
object DefaultRoutine {
    val THYRONORM = MedicineTemplate(
        key = "thyronorm",
        name = "Thyronorm",
        strength = "",
        kind = ItemKind.MEDICINE,
        form = PortionUnit.TABLET,
        dose = 1.0,
        times = listOf(LocalTime.of(8, 0)),
        foodRelation = FoodRelation.EMPTY_STOMACH,
        note = "Levothyroxine. Nothing to eat, and no tea or coffee, for 30 minutes after.",
    )

    val TELMA_40 = MedicineTemplate(
        key = "telma40",
        name = "Telma 40",
        strength = "40 mg",
        kind = ItemKind.MEDICINE,
        form = PortionUnit.TABLET,
        dose = 1.0,
        times = listOf(LocalTime.of(10, 0)),
        foodRelation = FoodRelation.AFTER_FOOD,
        raisesPotassium = true,
        note = "Telmisartan, for blood pressure. Missed doses matter most.",
    )

    val MULTIVITAMIN = MedicineTemplate(
        key = "multivitamin",
        name = "Multivitamin",
        strength = "",
        kind = ItemKind.SUPPLEMENT,
        form = PortionUnit.TABLET,
        dose = 1.0,
        times = listOf(LocalTime.of(10, 0)),
        foodRelation = FoodRelation.AFTER_FOOD,
        note = "Ask your doctor: multivitamins with iron or calcium are often kept about " +
            "4 hours from Thyronorm, and 10 AM is 2 hours after it.",
    )

    val ALL = listOf(THYRONORM, TELMA_40, MULTIVITAMIN)

    const val THYRONORM_FOOD_GAP_MINUTES = 30

    /** Rules for the routine, once the medicines have their database ids. */
    fun spacingRules(thyronormId: Long): List<SpacingRule> = listOf(
        SpacingRule(
            subjectItemId = thyronormId,
            target = SpacingTarget.AnyFood,
            minMinutes = THYRONORM_FOOD_GAP_MINUTES,
            onlyAfter = true,
            reason = "Thyronorm works best with nothing to eat or drink but water for 30 minutes.",
        ),
    )
}
