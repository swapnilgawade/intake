package app.intake.core

/** Food, drink and supplements share one catalogue so one timeline and one nutrient pipeline cover them. */
enum class ItemKind { FOOD, DRINK, SUPPLEMENT, MEDICINE }

/** Where an item's nutrient values came from, shown subtly so estimates are not read as lab values. */
enum class DataSource(val label: String, val confidence: Confidence) {
    INDB("Indian Nutrient Databank", Confidence.VERIFIED),
    IFCT("IFCT 2017", Confidence.VERIFIED),
    USDA("USDA FoodData Central", Confidence.VERIFIED),
    OPEN_FOOD_FACTS("Open Food Facts", Confidence.LABEL),
    LABEL("Nutrition label", Confidence.LABEL),
    CUSTOM("Custom", Confidence.USER),
    AI_ESTIMATE("Claude estimate", Confidence.ESTIMATE),
}

enum class Confidence { VERIFIED, LABEL, USER, ESTIMATE }
