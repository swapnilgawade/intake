package app.intake.core

import java.time.Duration

/** Something a logged item can conflict with. */
sealed interface SpacingTarget {
    /** Any food or drink except plain water. */
    data object AnyFood : SpacingTarget

    data class Item(val itemId: Long) : SpacingTarget
}

/**
 * "Keep [subjectItemId] at least [minMinutes] away from [target]."
 * With [onlyAfter] true, only things taken *after* the subject count (Thyronorm: nothing
 * to eat for 30 minutes afterwards; eating before it is a different rule).
 */
data class SpacingRule(
    val subjectItemId: Long,
    val target: SpacingTarget,
    val minMinutes: Int,
    val onlyAfter: Boolean,
    val reason: String,
)

/** The minimum a checker needs to know about a logged or proposed entry. */
data class TimedItem(
    val itemId: Long,
    val kind: ItemKind,
    val isPlainWater: Boolean,
    val atMillis: Long,
    val name: String,
)

data class SpacingWarning(val rule: SpacingRule, val conflictWith: TimedItem, val minutesApart: Long) {
    val message: String
        get() = "${conflictWith.name} is only $minutesApart min from it. ${rule.reason}"
}

object SpacingChecker {
    /**
     * Warnings that logging [proposed] would break, given the [others] already logged
     * (typically the surrounding 24 hours). Warnings never block a log; they inform it.
     */
    fun check(proposed: TimedItem, others: List<TimedItem>, rules: List<SpacingRule>): List<SpacingWarning> {
        val warnings = mutableListOf<SpacingWarning>()
        for (rule in rules) {
            for (other in others) {
                if (other === proposed) continue
                // The rule can apply with the proposed item as subject or as target.
                val (subject, target) = when {
                    proposed.itemId == rule.subjectItemId && matches(rule.target, other) -> proposed to other
                    other.itemId == rule.subjectItemId && matches(rule.target, proposed) -> other to proposed
                    else -> continue
                }
                val delta = Duration.ofMillis(target.atMillis - subject.atMillis).toMinutes()
                val tooClose = if (rule.onlyAfter) delta in 0 until rule.minMinutes
                else kotlin.math.abs(delta) < rule.minMinutes
                if (tooClose) {
                    val conflict = if (target === proposed) subject else target
                    warnings += SpacingWarning(rule, conflict, kotlin.math.abs(delta))
                }
            }
        }
        return warnings
    }

    private fun matches(target: SpacingTarget, item: TimedItem): Boolean = when (target) {
        SpacingTarget.AnyFood -> (item.kind == ItemKind.FOOD || item.kind == ItemKind.DRINK) && !item.isPlainWater
        is SpacingTarget.Item -> item.itemId == target.itemId
    }
}
