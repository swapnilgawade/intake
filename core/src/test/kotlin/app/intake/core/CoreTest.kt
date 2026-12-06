package app.intake.core

import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NutrientTotalsTest {
    @Test
    fun scalesPer100gByGrams() {
        val t = NutrientTotals.forGrams(mapOf(Nutrient.ENERGY to 200.0, Nutrient.PROTEIN to 10.0), 150.0)
        assertEquals(300.0, t[Nutrient.ENERGY]!!, 1e-9)
        assertEquals(15.0, t[Nutrient.PROTEIN]!!, 1e-9)
    }

    @Test
    fun missingValuesStayUnknownNotZero() {
        val a = NutrientTotals.forGrams(mapOf(Nutrient.ENERGY to 100.0, Nutrient.VITAMIN_B12 to 1.0), 100.0)
        val b = NutrientTotals.forGrams(mapOf(Nutrient.ENERGY to 50.0), 100.0)
        val day = a + b
        assertEquals(150.0, day[Nutrient.ENERGY]!!, 1e-9)
        assertEquals(1.0, day[Nutrient.VITAMIN_B12]!!, 1e-9)
        assertTrue(day.isPartial(Nutrient.VITAMIN_B12))
        assertFalse(day.isPartial(Nutrient.ENERGY))
        assertNull(NutrientTotals.forGrams(emptyMap(), 100.0)[Nutrient.SODIUM])
    }
}

class PortionTest {
    @Test
    fun resolvesGrams() {
        assertEquals(300.0, Portion(PortionUnit.KATORI, 150.0).grams(2.0), 1e-9)
        assertEquals(20.0, Portion(PortionUnit.ROTI, 40.0).grams(0.5), 1e-9)
    }

    @Test
    fun formatsQuantities() {
        assertEquals("2", formatQuantity(2.0))
        assertEquals("1.5", formatQuantity(1.5))
        assertEquals("0.25", formatQuantity(0.25))
    }
}

class MealSlotTest {
    @Test
    fun defaultsByTime() {
        assertEquals(MealSlot.BREAKFAST, MealSlot.forTime(LocalTime.of(8, 45)))
        assertEquals(MealSlot.LUNCH, MealSlot.forTime(LocalTime.of(13, 30)))
        assertEquals(MealSlot.SNACKS, MealSlot.forTime(LocalTime.of(17, 0)))
        assertEquals(MealSlot.DINNER, MealSlot.forTime(LocalTime.of(21, 0)))
    }
}

class LocalDayTest {
    @Test
    fun dayFollowsIndianTime() {
        val bounds = LocalDay.boundsMillis(LocalDate.of(2026, 12, 4), ZoneId.of("Asia/Kolkata"))
        // 4 Dec 00:00 IST is 3 Dec 18:30 UTC.
        assertEquals(java.time.Instant.parse("2026-12-03T18:30:00Z").toEpochMilli(), bounds.first)
        assertEquals(24L * 3600 * 1000, bounds.last - bounds.first + 1)
    }
}

class SpacingTest {
    private val thyronormId = 1L
    private val rules = DefaultRoutine.spacingRules(thyronormId)
    private val min = 60_000L
    private val thyronorm = TimedItem(thyronormId, ItemKind.MEDICINE, false, 0, "Thyronorm")

    private fun food(atMin: Long, name: String = "Poha", water: Boolean = false, kind: ItemKind = ItemKind.FOOD) =
        TimedItem(99, kind, water, atMin * min, name)

    @Test
    fun breakfastTwentyMinutesAfterThyronormWarns() {
        val w = SpacingChecker.check(food(20), listOf(thyronorm), rules)
        assertEquals(1, w.size)
        assertEquals(20, w[0].minutesApart)
    }

    @Test
    fun teaCountsAsFoodButWaterDoesNot() {
        assertEquals(1, SpacingChecker.check(food(10, "Chai", kind = ItemKind.DRINK), listOf(thyronorm), rules).size)
        assertTrue(SpacingChecker.check(food(10, "Water", water = true, kind = ItemKind.DRINK), listOf(thyronorm), rules).isEmpty())
    }

    @Test
    fun thirtyMinutesOrMoreIsFine() {
        assertTrue(SpacingChecker.check(food(30), listOf(thyronorm), rules).isEmpty())
        assertTrue(SpacingChecker.check(food(45), listOf(thyronorm), rules).isEmpty())
    }

    @Test
    fun foodBeforeThyronormIsNotThisRule() {
        assertTrue(SpacingChecker.check(food(-10), listOf(thyronorm), rules).isEmpty())
    }

    @Test
    fun loggingThyronormLateAfterFoodWarnsToo() {
        // Breakfast at 8:20 already logged, then Thyronorm back-dated to 8:00.
        val w = SpacingChecker.check(thyronorm, listOf(food(20)), rules)
        assertEquals(1, w.size)
        assertEquals("Poha", w[0].conflictWith.name)
    }
}

class PotassiumGuardTest {
    @Test
    fun blocksPotassiumSaltsAndSupplements() {
        assertTrue(PotassiumGuard.isBlocked("Tata Lite Salt"))
        assertTrue(PotassiumGuard.isBlocked("Low sodium salt"))
        assertTrue(PotassiumGuard.isBlocked("Potassium chloride powder"))
        assertTrue(PotassiumGuard.isBlocked("Seasoning", aliases = listOf("salt substitute")))
    }

    @Test
    fun allowsOrdinaryFoods() {
        assertFalse(PotassiumGuard.isBlocked("Banana"))
        assertFalse(PotassiumGuard.isBlocked("Washed moong dal"))
        assertFalse(PotassiumGuard.isBlocked("Lassi"))
    }

    @Test
    fun filterOnlyAppliesWhenGuardActive() {
        val foods = listOf("Lite salt", "Curd")
        assertEquals(listOf("Curd"), PotassiumGuard.filter(foods, guardActive = true) { it })
        assertEquals(foods, PotassiumGuard.filter(foods, guardActive = false) { it })
    }

    @Test
    fun telmaIsMarkedPotassiumRaising() {
        assertTrue(DefaultRoutine.TELMA_40.raisesPotassium)
    }
}

class FoodSearchTest {
    @Test
    fun matchesAliasesAndRanksPrefixFirst() {
        val foods = listOf(
            "Fish curry" to listOf("Machli curry"),
            "Fried fish" to listOf("Tali hui machli"),
            "Chicken curry" to emptyList(),
        )
        val r = FoodSearch.rank("machli", foods, { it.first }, { it.second })
        assertEquals(listOf("Fish curry", "Fried fish"), r.map { it.first })
        assertEquals("Fish curry", FoodSearch.rank("fish cur", foods, { it.first }, { it.second }).first().first)
        assertTrue(FoodSearch.rank("xyz", foods, { it.first }, { it.second }).isEmpty())
    }
}

class SeedFileTest {
    private val seed by lazy {
        val f = listOf("../app/src/main/assets/seed/foods.json", "app/src/main/assets/seed/foods.json")
            .map(::File).first { it.exists() }
        SeedParser.parse(f.readText())
    }

    @Test
    fun bundledSeedParsesWithIndianStaples() {
        assertEquals(1014, seed.foods.size)
        val names = seed.foods.map { it.name }.toSet()
        listOf("Chapati", "Boiled rice", "Hot tea", "Fish curry", "Washed moong dal").forEach {
            assertTrue(it in names, "missing $it")
        }
        assertTrue(seed.foods.map { it.code }.toSet().size == seed.foods.size, "codes must be unique")
    }

    @Test
    fun everyFoodHasEnergyAndAPortion() {
        seed.foods.forEach { f ->
            assertTrue(f.nutrients().containsKey(Nutrient.ENERGY), "${f.name} has no energy")
            assertTrue(f.toPortions().isNotEmpty(), "${f.name} has no portion")
        }
    }

    @Test
    fun chapatiPortionIsRoti() {
        val roti = seed.foods.first { it.name == "Chapati" }.toPortions().first()
        assertEquals(PortionUnit.ROTI, roti.unit)
        assertTrue(roti.gramsPerUnit in 25.0..60.0, "roti weighs ${roti.gramsPerUnit} g")
    }
}

class ProvisionalTargetsTest {
    @Test
    fun matchesSpecMiddleCase() {
        assertEquals(1980.0, ProvisionalTargets.ENERGY.amount)
        assertEquals(133.0, ProvisionalTargets.PROTEIN.amount)
        assertEquals(3570.0, ProvisionalTargets.WATER.amount, 1e-9)
        assertEquals(1500.0, ProvisionalTargets.SODIUM.aim)
    }
}

class MealEstimateTest {
    private val sample = """
        {"items":[
          {"name":"Roti (Chapati)","kind":"FOOD","quantity":2,"unit":"ROTI","unit_label":"roti","grams":80,
           "nutrients":{"energy_kcal":240,"protein_g":8,"carb_g":46,"fat_g":3,"fibre_g":6,"sfa_g":0.5,
           "freesugar_g":0,"sodium_mg":300,"potassium_mg":160,"calcium_mg":20,"iron_mg":2,"water_ml":25}},
          {"name":"Chicken curry","kind":"FOOD","quantity":1,"unit":"KATORI","unit_label":"katori","grams":150,
           "nutrients":{"energy_kcal":225,"protein_g":20,"carb_g":6,"fat_g":13,"fibre_g":1,"sfa_g":3,
           "freesugar_g":2,"sodium_mg":550,"potassium_mg":350,"calcium_mg":30,"iron_mg":1.5,"water_ml":100}},
          {"name":"Bad","kind":"FOOD","quantity":0,"unit":"PIECE","unit_label":"piece","grams":0,"nutrients":{"energy_kcal":1}}
        ],"note":"Home-style curry."}
    """.trimIndent()

    @Test
    fun parsesAndDropsInvalidItems() {
        val e = MealEstimateParser.parse(sample)
        assertEquals(2, e.items.size)
        assertEquals("Home-style curry.", e.note)
    }

    @Test
    fun convertsToPortionAndPer100g() {
        val roti = MealEstimateParser.parse(sample).items.first()
        assertEquals(40.0, roti.portion().gramsPerUnit, 1e-9)
        assertEquals("roti", roti.portion().label)
        assertEquals(300.0, roti.per100g()[Nutrient.ENERGY]!!, 1e-9)
        assertEquals(240.0, roti.totals()[Nutrient.ENERGY]!!, 1e-9)
    }

    @Test
    fun scalesQuantityWeightAndNutrients() {
        val roti = MealEstimateParser.parse(sample).items.first().scaledTo(3.0)
        assertEquals(120.0, roti.grams, 1e-9)
        assertEquals(360.0, roti.totals()[Nutrient.ENERGY]!!, 1e-9)
        assertEquals(40.0, roti.portion().gramsPerUnit, 1e-9)
    }

    @Test
    fun schemaRequiresEveryEstimatedNutrient() {
        @Suppress("UNCHECKED_CAST")
        val item = ((ClaudeMealEstimator.SCHEMA["properties"] as Map<String, Any>)["items"] as Map<String, Any>)["items"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val nutrients = (item["properties"] as Map<String, Any>)["nutrients"] as Map<String, Any>
        assertEquals(ClaudeMealEstimator.ESTIMATED_NUTRIENTS.map { it.code }, nutrients["required"])
        assertTrue(Nutrient.ENERGY.code in (nutrients["required"] as List<*>))
    }
}

class SchemaJsonTest {
    @Test
    fun schemaConvertsToNestedJson() {
        val schema = com.anthropic.models.beta.messages.BetaJsonOutputFormat.Schema.builder().apply {
            ClaudeMealEstimator.SCHEMA.forEach { (k, v) -> putAdditionalProperty(k, com.anthropic.core.JsonValue.from(v)) }
        }.build()
        val text = com.anthropic.core.jsonMapper().writeValueAsString(schema)
        assertTrue("\"additionalProperties\":false" in text, text)
        assertTrue("\"energy_kcal\":{\"type\":\"number\"}" in text, text)
    }
}

class ReminderTimesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(s: String) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun laterTodayOrTomorrow() {
        // Saturday 5 Dec 2026, 7:30 AM -> today 8:00
        assertEquals(at("2026-12-05T08:00"), ReminderTimes.nextOccurrence(LocalTime.of(8, 0), 127, at("2026-12-05T07:30"), zone))
        // 9:00 AM -> tomorrow 8:00
        assertEquals(at("2026-12-06T08:00"), ReminderTimes.nextOccurrence(LocalTime.of(8, 0), 127, at("2026-12-05T09:00"), zone))
    }

    @Test
    fun respectsDaysAndEndDate() {
        val weekdays = 0b0011111
        // Saturday -> next Monday
        assertEquals(at("2026-12-07T10:00"), ReminderTimes.nextOccurrence(LocalTime.of(10, 0), weekdays, at("2026-12-05T09:00"), zone))
        assertNull(ReminderTimes.nextOccurrence(LocalTime.of(10, 0), 127, at("2026-12-05T11:00"), zone, end = LocalDate.of(2026, 12, 5)))
    }

    @Test
    fun parsesTimesAndDaysLeft() {
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 30)), ReminderTimes.parseTimes("08:00, 20:30,bad"))
        assertEquals(7, ReminderTimes.daysLeft(7, 1.0, 1))
        assertEquals(3, ReminderTimes.daysLeft(7, 1.0, 2))
        assertNull(ReminderTimes.daysLeft(null, 1.0, 1))
    }
}

class TargetsTest {
    @Test
    fun matchesSpecTableAt35PercentBodyFat() {
        val t = TargetsEngine.compute(102.0, 35.0)
        assertTrue(t.fromBodyData)
        assertEquals(1980.0, t.energyKcal, 10.0)
        assertEquals(133.0, t.proteinG, 1.0)
    }

    @Test
    fun matchesSpecTableAt30And40() {
        assertEquals(2130.0, TargetsEngine.compute(102.0, 30.0).energyKcal, 10.0)
        assertEquals(143.0, TargetsEngine.compute(102.0, 30.0).proteinG, 1.0)
        assertEquals(1830.0, TargetsEngine.compute(102.0, 40.0).energyKcal, 10.0)
        assertEquals(122.0, TargetsEngine.compute(102.0, 40.0).proteinG, 1.0)
    }

    @Test
    fun neverBelowFloorOrBmr() {
        val t = TargetsEngine.compute(55.0, 40.0)
        assertTrue(t.energyKcal >= TargetsEngine.CALORIE_FLOOR)
    }

    @Test
    fun fallsBackWithoutBodyFat() {
        val t = TargetsEngine.compute(102.0, null)
        assertFalse(t.fromBodyData)
        assertEquals(ProvisionalTargets.ENERGY.amount, t.energyKcal)
    }
}

class BodyStatsTest {
    private val day = BodyStats.DAY_MS
    private val now = 100 * day

    @Test
    fun movingAverageUsesLastSevenDays() {
        val r = listOf(Reading(now - 10 * day, 200.0), Reading(now - 2 * day, 100.0), Reading(now - day, 102.0))
        assertEquals(101.0, BodyStats.movingAverage(r, now)!!, 1e-9)
        assertNull(BodyStats.movingAverage(emptyList(), now))
    }

    @Test
    fun flagsMuscleLossOnlyWhenWeightAlsoFalls() {
        val muscle = listOf(Reading(now - 25 * day, 34.0), Reading(now - day, 33.2))
        val weightDown = listOf(Reading(now - 25 * day, 103.0), Reading(now - day, 101.0))
        val weightUp = listOf(Reading(now - 25 * day, 101.0), Reading(now - day, 103.0))
        assertTrue(BodyStats.muscleLossWarning(muscle, weightDown, now))
        assertFalse(BodyStats.muscleLossWarning(muscle, weightUp, now))
        assertFalse(BodyStats.muscleLossWarning(listOf(Reading(now - day, 33.0)), weightDown, now))
    }
}

class PreferenceTest {
    private val day = BodyStats.DAY_MS

    @Test
    fun recentRatingsWeighMore() {
        val now = 100 * day
        val p = Preference.score(listOf(5 to now, 1 to now - 60 * day), now)!!
        assertTrue(p > 4.0, "got $p")
        assertNull(Preference.score(emptyList(), now))
    }
}

class RecommenderTest {
    private val goals = Recommender.Goals(energyKcal = 1980.0, proteinG = 133.0, fibreG = 30.0, sodiumCapMg = 2000.0)

    private fun food(id: Long, name: String, grams: Double, kcal: Double, protein: Double, sodium: Double,
                     fibre: Double = 1.0, pref: Double? = null, recent: Boolean = false) =
        Candidate(id, name, emptyList(), ItemKind.FOOD, Portion(PortionUnit.SERVING, grams, "bowl"),
            mapOf(Nutrient.ENERGY to kcal, Nutrient.PROTEIN to protein, Nutrient.SODIUM to sodium, Nutrient.FIBRE to fibre),
            pref, recent)

    private val eaten = NutrientTotals(mapOf(Nutrient.ENERGY to 900.0, Nutrient.PROTEIN to 40.0, Nutrient.SODIUM to 1200.0, Nutrient.FIBRE to 20.0))

    @Test
    fun picksProteinWithoutBlowingSodium() {
        val grilledFish = food(1, "Tandoori fish", 100.0, 150.0, 22.0, 300.0)
        val saltyCurry = food(2, "Restaurant chicken curry", 250.0, 200.0, 10.0, 600.0)
        val pickle = food(3, "Mango pickle", 15.0, 300.0, 1.0, 12000.0)
        val s = Recommender.suggest(listOf(saltyCurry, pickle, grilledFish), eaten, goals, potassiumGuard = true)
        assertEquals("Tandoori fish", s.first().candidate.name)
        assertTrue(s.none { it.candidate.name == "Mango pickle" && it.score > s.first().score })
        assertTrue("protein" in s.first().reason, s.first().reason)
    }

    @Test
    fun skipsDislikedAndPotassiumSalt() {
        val disliked = food(1, "Boiled egg", 100.0, 150.0, 13.0, 120.0, pref = 1.5)
        val liteSalt = food(2, "Lite salt seasoning", 100.0, 50.0, 0.0, 0.0, fibre = 30.0)
        val ok = food(3, "Paneer bhurji", 150.0, 180.0, 12.0, 300.0)
        val names = Recommender.suggest(listOf(disliked, liteSalt, ok), eaten, goals, potassiumGuard = true).map { it.candidate.name }
        assertEquals(listOf("Paneer bhurji"), names)
    }

    @Test
    fun likedFoodRanksAboveEqualUnrated() {
        val a = food(1, "Dal A", 200.0, 100.0, 7.0, 200.0, fibre = 3.0)
        val b = food(2, "Dal B", 200.0, 100.0, 7.0, 200.0, fibre = 3.0, pref = 5.0, recent = true)
        assertEquals("Dal B", Recommender.suggest(listOf(a, b), eaten, goals, true).first().candidate.name)
    }

    @Test
    fun noSuggestionsWhenGoalsMet() {
        val full = NutrientTotals(mapOf(Nutrient.PROTEIN to 140.0, Nutrient.FIBRE to 35.0, Nutrient.CALCIUM to 1100.0, Nutrient.POTASSIUM to 3600.0))
        assertTrue(Recommender.suggest(listOf(food(1, "X", 100.0, 100.0, 10.0, 100.0)), full, goals, true).isEmpty())
    }
}

class RecommenderOnSeedTest {
    @Test
    fun suggestsSensibleIndianFoodsForAProteinGap() {
        val f = listOf("../app/src/main/assets/seed/foods.json", "app/src/main/assets/seed/foods.json").map(::File).first { it.exists() }
        val seed = SeedParser.parse(f.readText())
        val candidates = seed.foods.mapIndexedNotNull { i, food ->
            val portion = Recommender.normalPortion(food.toPortions()) ?: return@mapIndexedNotNull null
            Candidate(i.toLong(), food.name, food.aliases, food.kind, portion, food.nutrients(), null, false)
        }
        val eaten = NutrientTotals(mapOf(
            Nutrient.ENERGY to 1100.0, Nutrient.PROTEIN to 45.0, Nutrient.SODIUM to 1300.0, Nutrient.FIBRE to 15.0,
            Nutrient.CALCIUM to 550.0, Nutrient.POTASSIUM to 1900.0,
        ))
        val goals = Recommender.Goals(1980.0, 133.0, 30.0, 2000.0)
        val s = Recommender.suggest(candidates, eaten, goals, potassiumGuard = true)
        s.forEach { System.out.println("REC ${it.score.toInt()}  ${it.candidate.name} [${it.candidate.portion.label} ${it.candidate.portion.gramsPerUnit} g]: ${it.reason}") }
        assertEquals(5, s.size)
        s.forEach {
            assertTrue(it.candidate.perPortion(Nutrient.SODIUM) <= 700.0, "${it.candidate.name} too salty")
            assertTrue(it.candidate.perPortion(Nutrient.ENERGY) <= 550.0, "${it.candidate.name} too big")
            assertFalse(Recommender.isCondiment(it.candidate.name))
        }
    }
}

class NutrientGridTest {
    private val targets = DailyTargets(2000.0, 130.0, 30.0, 3500.0, basis = "test", fromBodyData = false)

    private fun cell(cells: List<GridCell>, n: Nutrient) = cells.first { it.nutrient == n }

    @Test
    fun coloursLimitsAndGoals() {
        val totals = NutrientTotals(
            known = mapOf(
                Nutrient.SODIUM to 1700.0, Nutrient.SATURATED_FAT to 30.0, Nutrient.PROTEIN to 125.0,
                Nutrient.CALCIUM to 300.0, Nutrient.POTASSIUM to 1000.0, Nutrient.ENERGY to 1200.0,
            ),
        )
        val cells = NutrientGrid.cells(totals, targets)
        assertEquals(NutrientGrid.ORDER.size, cells.size)
        assertEquals(GridStatus.NEAR_LIMIT, cell(cells, Nutrient.SODIUM).status)
        assertEquals(GridStatus.OVER, cell(cells, Nutrient.SATURATED_FAT).status)
        assertEquals(GridStatus.ON_TRACK, cell(cells, Nutrient.PROTEIN).status)
        assertEquals(GridStatus.UNDER, cell(cells, Nutrient.CALCIUM).status)
        assertEquals(30, cell(cells, Nutrient.CALCIUM).percent)
        assertEquals(GridStatus.ON_TRACK, cell(cells, Nutrient.ENERGY).status)
        assertEquals(GridStatus.NO_DATA, cell(cells, Nutrient.ZINC).status)
    }

    @Test
    fun potassiumIsNeverFlaggedLow() {
        val cells = NutrientGrid.cells(NutrientTotals(known = mapOf(Nutrient.POTASSIUM to 10.0)), targets)
        assertEquals(GridStatus.INFO, cell(cells, Nutrient.POTASSIUM).status)
    }
}
