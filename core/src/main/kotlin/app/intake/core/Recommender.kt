package app.intake.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** How much a dish was liked, 1 (disliked) to 5 (loved). */
enum class Liking(val score: Int, val label: String, val emoji: String) {
    LOVED(5, "Loved", "😍"),
    LIKED(4, "Liked", "🙂"),
    OKAY(3, "Okay", "😐"),
    MEH(2, "Meh", "😕"),
    DISLIKED(1, "Disliked", "🙁");

    companion object {
        fun of(score: Int): Liking? = entries.firstOrNull { it.score == score }
    }
}

/** Optional tags after eating, used later to spot patterns. */
val RATING_TAGS = listOf("too salty", "too oily", "too sweet", "heavy", "felt bloated", "felt energetic")

object Preference {
    /** Half-life for rating weight: a rating from 30 days ago counts half as much as today's. */
    const val HALF_LIFE_DAYS = 30.0

    /** Recency-weighted average of (score, ratedAtMillis) pairs; null when unrated. */
    fun score(ratings: List<Pair<Int, Long>>, nowMillis: Long): Double? {
        if (ratings.isEmpty()) return null
        var sum = 0.0
        var weights = 0.0
        for ((score, at) in ratings) {
            val ageDays = max(0.0, (nowMillis - at) / BodyStats.DAY_MS.toDouble())
            val w = 0.5.pow(ageDays / HALF_LIFE_DAYS)
            sum += score * w
            weights += w
        }
        return sum / weights
    }
}

/** A food that could be suggested, with one normal portion. */
data class Candidate(
    val itemId: Long,
    val name: String,
    val aliases: List<String>,
    val kind: ItemKind,
    val portion: Portion,
    val per100g: Map<Nutrient, Double>,
    /** Recency-weighted liking, 1 to 5, or null when never rated. */
    val preference: Double?,
    /** Logged in the last 30 days, a sign it's something actually eaten at home. */
    val eatenRecently: Boolean,
) {
    fun perPortion(n: Nutrient): Double = (per100g[n] ?: 0.0) * portion.gramsPerUnit / 100.0
}

data class Suggestion(val candidate: Candidate, val score: Double, val reason: String)

/**
 * Rule-based suggestions from the spec (F8): find the nutrients with the biggest gap,
 * score each food by how much of the gap one portion closes, penalise foods that push
 * sodium, sugar, saturated fat or calories over, boost liked and familiar foods, and leave
 * out dislikes and anything the potassium guard blocks.
 */
object Recommender {
    /** Daily goals the recommender tries to fill. Potassium is kept at the RDA from food only. */
    data class Goals(
        val energyKcal: Double,
        val proteinG: Double,
        val fibreG: Double,
        val sodiumCapMg: Double,
        val calciumMg: Double = 1000.0,
        val potassiumMg: Double = 3500.0,
        val freeSugarCapG: Double = energyKcal * 0.05 / 4,
        val satFatCapG: Double = energyKcal * 0.10 / 9,
    ) {
        companion object {
            fun from(t: DailyTargets) = Goals(t.energyKcal, t.proteinG, t.fibreG, t.sodiumCapMg)
        }
    }

    private val CONDIMENT = Regex(
        "\\b(pickle|achar|chutney|sauce|dip|dressing|papad|stock|baghar|tadka|tempering|masala powder|jam|syrup|spread|ketchup)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Pickles, chutneys and sauces are eaten in spoonfuls, so they're never suggested to fill a gap. */
    fun isCondiment(name: String): Boolean = CONDIMENT.containsMatchIn(name)

    /**
     * One realistic portion: a katori when the food has one, otherwise its own serving if that
     * is a single helping (some recipe servings in the databank are whole batches), else null.
     */
    fun normalPortion(portions: List<Portion>): Portion? {
        portions.firstOrNull { it.unit == PortionUnit.KATORI }?.let { return it }
        return portions.firstOrNull {
            it.unit != PortionUnit.GRAM && it.unit != PortionUnit.ML && it.gramsPerUnit in 20.0..350.0
        }
    }

    private val FILL = listOf(Nutrient.PROTEIN, Nutrient.FIBRE, Nutrient.CALCIUM, Nutrient.POTASSIUM)

    /** Protein matters most for keeping muscle in a deficit; minerals count for less. */
    private fun weight(n: Nutrient): Double = when (n) {
        Nutrient.PROTEIN -> 2.0
        Nutrient.FIBRE -> 1.0
        else -> 0.5
    }

    private fun goalFor(n: Nutrient, g: Goals): Double = when (n) {
        Nutrient.PROTEIN -> g.proteinG
        Nutrient.FIBRE -> g.fibreG
        Nutrient.CALCIUM -> g.calciumMg
        Nutrient.POTASSIUM -> g.potassiumMg
        else -> 0.0
    }

    /** The nutrients still most short, as (nutrient, remaining amount), biggest relative gap first. */
    fun gaps(eaten: NutrientTotals, goals: Goals, count: Int = 3): List<Pair<Nutrient, Double>> =
        FILL.map { n -> n to (goalFor(n, goals) - (eaten[n] ?: 0.0)) }
            .filter { (n, remaining) -> remaining > goalFor(n, goals) * 0.1 }
            .sortedByDescending { (n, remaining) -> weight(n) * remaining / goalFor(n, goals) }
            .take(count)

    fun suggest(
        candidates: List<Candidate>,
        eaten: NutrientTotals,
        goals: Goals,
        potassiumGuard: Boolean,
        limit: Int = 5,
    ): List<Suggestion> {
        val gaps = gaps(eaten, goals)
        if (gaps.isEmpty()) return emptyList()
        val kcalLeft = goals.energyKcal - (eaten[Nutrient.ENERGY] ?: 0.0)
        val sodiumLeft = goals.sodiumCapMg - (eaten[Nutrient.SODIUM] ?: 0.0)
        val sugarLeft = goals.freeSugarCapG - (eaten[Nutrient.FREE_SUGAR] ?: 0.0)
        val satLeft = goals.satFatCapG - (eaten[Nutrient.SATURATED_FAT] ?: 0.0)

        val pool = candidates
            .filter { it.preference == null || it.preference >= 2.5 }
            .filter { !(potassiumGuard && PotassiumGuard.isBlocked(it.name, it.aliases)) }
            .filter { it.perPortion(Nutrient.ENERGY) > 20 && !isCondiment(it.name) }
            // A single suggestion shouldn't take more than 60% of what's left for the day.
            .filter { kcalLeft <= 0 || it.perPortion(Nutrient.ENERGY) <= max(kcalLeft * 0.6, 150.0) }

        return pool.mapNotNull { c ->
            val kcal = c.perPortion(Nutrient.ENERGY)
            // How much of each gap one portion closes, capped at the gap itself.
            val fill = gaps.sumOf { (n, remaining) -> weight(n) * min(c.perPortion(n), remaining) / goalFor(n, goals) }
            if (fill <= 0.02) return@mapNotNull null
            var score = fill * 100
            // Prefer foods that are dense in what's missing rather than just big.
            score *= 1.0 + 0.5 * (fill / max(kcal / goals.energyKcal, 0.01)).coerceAtMost(4.0) / 4.0
            fun over(amount: Double, left: Double, cap: Double) = max(0.0, amount - max(left, 0.0)) / cap
            score -= 120 * over(c.perPortion(Nutrient.SODIUM), sodiumLeft, goals.sodiumCapMg)
            score -= 80 * over(kcal, kcalLeft, goals.energyKcal)
            score -= 40 * over(c.perPortion(Nutrient.FREE_SUGAR), sugarLeft, goals.freeSugarCapG)
            score -= 40 * over(c.perPortion(Nutrient.SATURATED_FAT), satLeft, goals.satFatCapG)
            // Sodium-heavy foods are penalised even within the cap, since lowering BP is a goal.
            score -= 40 * c.perPortion(Nutrient.SODIUM) / goals.sodiumCapMg
            score -= 20 * kcal / goals.energyKcal
            c.preference?.let { score += (it - 3.0) * 8 }
            if (c.eatenRecently) score += 6
            // Explain with the gap this food helps most with.
            val main = gaps.maxBy { (n, remaining) -> weight(n) * min(c.perPortion(n), remaining) / goalFor(n, goals) }
            Suggestion(c, score, reason(c, main))
        }.sortedByDescending { it.score }.take(limit)
    }

    private fun reason(c: Candidate, main: Pair<Nutrient, Double>): String {
        val (n, remaining) = main
        val adds = c.perPortion(n)
        val pct = (min(adds, remaining) / remaining * 100).roundToInt()
        val amount = if (adds >= 10) adds.roundToInt().toString() else formatQuantity((adds * 10).roundToInt() / 10.0)
        return "1 ${c.portion.label} adds $amount ${n.unit} ${n.label.lowercase()}, $pct% of what you still need " +
            "(${c.perPortion(Nutrient.ENERGY).roundToInt()} kcal, ${c.perPortion(Nutrient.SODIUM).roundToInt()} mg sodium)."
    }
}
