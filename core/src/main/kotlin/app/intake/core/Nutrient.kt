package app.intake.core

/** How a nutrient is judged against its daily target. */
enum class NutrientKind { ENERGY, MACRO, MICRO, LIMIT }

/**
 * The nutrients the app tracks. [code] is the stable key stored in the database and in
 * the seed file, so never rename a code; add a new entry instead.
 */
enum class Nutrient(val code: String, val label: String, val unit: String, val kind: NutrientKind) {
    ENERGY("energy_kcal", "Energy", "kcal", NutrientKind.ENERGY),
    PROTEIN("protein_g", "Protein", "g", NutrientKind.MACRO),
    CARBS("carb_g", "Carbohydrate", "g", NutrientKind.MACRO),
    FAT("fat_g", "Fat", "g", NutrientKind.MACRO),
    FIBRE("fibre_g", "Fibre", "g", NutrientKind.MACRO),
    SATURATED_FAT("sfa_g", "Saturated fat", "g", NutrientKind.LIMIT),
    FREE_SUGAR("freesugar_g", "Sugar", "g", NutrientKind.LIMIT),
    SODIUM("sodium_mg", "Sodium", "mg", NutrientKind.LIMIT),
    CHOLESTEROL("cholesterol_mg", "Cholesterol", "mg", NutrientKind.LIMIT),
    POTASSIUM("potassium_mg", "Potassium", "mg", NutrientKind.MICRO),
    CALCIUM("calcium_mg", "Calcium", "mg", NutrientKind.MICRO),
    IRON("iron_mg", "Iron", "mg", NutrientKind.MICRO),
    MAGNESIUM("magnesium_mg", "Magnesium", "mg", NutrientKind.MICRO),
    ZINC("zinc_mg", "Zinc", "mg", NutrientKind.MICRO),
    VITAMIN_A("vita_ug", "Vitamin A", "µg", NutrientKind.MICRO),
    VITAMIN_B12("vitb12_ug", "Vitamin B12", "µg", NutrientKind.MICRO),
    FOLATE("folate_ug", "Folate", "µg", NutrientKind.MICRO),
    VITAMIN_C("vitc_mg", "Vitamin C", "mg", NutrientKind.MICRO),
    VITAMIN_D("vitd_ug", "Vitamin D", "µg", NutrientKind.MICRO),
    WATER("water_ml", "Water", "ml", NutrientKind.MICRO);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: String): Nutrient? = byCode[code]
    }
}
