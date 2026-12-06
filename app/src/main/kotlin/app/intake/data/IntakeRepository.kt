package app.intake.data

import androidx.room.withTransaction
import app.intake.core.BodyStats
import app.intake.core.Candidate
import app.intake.core.DailyTargets
import app.intake.core.DataSource
import app.intake.core.Preference
import app.intake.core.Recommender
import app.intake.core.Suggestion
import app.intake.core.EstimatedItem
import app.intake.core.FoodSearch
import app.intake.core.ItemKind
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.NutrientTotals
import app.intake.core.Portion
import app.intake.core.PortionUnit
import app.intake.core.SpacingChecker
import app.intake.core.SpacingRule
import app.intake.core.SpacingTarget
import app.intake.core.TimedItem
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class TimelineEntry(val row: EntryRow, val totals: NutrientTotals)

data class DayLog(val date: LocalDate, val entries: List<TimelineEntry>, val totals: NutrientTotals) {
    val waterMl: Double get() = totals[Nutrient.WATER] ?: 0.0
}

data class DoseItem(
    val schedule: MedicationScheduleEntity,
    val item: ItemEntity,
    val scheduledAt: Long,
    val time: LocalTime,
    val event: DoseEventEntity?,
)

class IntakeRepository(private val db: IntakeDatabase, private val zone: ZoneId = LocalDay.DEFAULT_ZONE) {
    private val items = db.items()
    private val intake = db.intake()
    private val meds = db.medication()

    // ---- Catalogue -------------------------------------------------------------------

    fun loggableItems(): Flow<List<ItemEntity>> = items.loggable()

    fun recentItems(): Flow<List<ItemEntity>> = items.recent()

    fun search(query: String, all: List<ItemEntity>, limit: Int = 50): List<ItemEntity> =
        FoodSearch.rank(query, all, { it.name }, { it.aliasList() }).take(limit)

    suspend fun item(id: Long): ItemEntity? = items.get(id)

    suspend fun portions(itemId: Long): List<PortionUnitEntity> = items.portions(itemId)

    suspend fun nutrientsPer100g(itemId: Long): Map<Nutrient, Double> =
        items.nutrients(itemId).mapNotNull { v -> Nutrient.fromCode(v.nutrientCode)?.let { it to v.amountPer100g } }.toMap()

    suspend fun findByName(kind: ItemKind, name: String): ItemEntity? = items.findByName(kind.name, name)

    suspend fun findBySourceRef(source: String, ref: String): ItemEntity? = items.findBySourceRef(source, ref)

    // ---- Timeline --------------------------------------------------------------------

    @OptIn(ExperimentalCoroutinesApi::class)
    fun day(date: LocalDate): Flow<DayLog> {
        val bounds = LocalDay.boundsMillis(date, zone)
        return intake.between(bounds.first, bounds.last + 1).map { rows ->
            val nutrientsByItem = items.nutrientsFor(rows.map { it.itemId }.distinct())
                .groupBy { it.itemId }
                .mapValues { (_, vs) ->
                    vs.mapNotNull { v -> Nutrient.fromCode(v.nutrientCode)?.let { it to v.amountPer100g } }.toMap()
                }
            val entries = rows.map { row ->
                // Medicines without a nutrient profile add nothing, rather than counting as unknown.
                val per100 = nutrientsByItem[row.itemId]
                val totals = if (per100 == null && row.kind == ItemKind.MEDICINE) NutrientTotals.EMPTY
                else NutrientTotals.forGrams(per100 ?: emptyMap(), row.gramsResolved)
                TimelineEntry(row, totals)
            }
            DayLog(date, entries, NutrientTotals.sum(entries.map { it.totals }))
        }
    }

    suspend fun log(
        itemId: Long,
        quantity: Double,
        portion: Portion,
        consumedAt: Long,
        slot: MealSlot,
        method: InputMethod,
    ): Long = intake.insert(
        IntakeEntryEntity(
            itemId = itemId,
            quantity = quantity,
            unit = portion.unit,
            unitLabel = portion.label,
            gramsResolved = portion.grams(quantity),
            consumedAt = consumedAt,
            zoneId = zone.id,
            mealSlot = slot,
            inputMethod = method,
        )
    )

    suspend fun entry(id: Long): IntakeEntryEntity? = intake.get(id)

    /** Changes quantity, portion, time or meal of an existing entry. */
    suspend fun updateEntry(id: Long, quantity: Double, portion: Portion, consumedAt: Long, slot: MealSlot) {
        val e = intake.get(id) ?: return
        intake.update(
            e.copy(
                quantity = quantity,
                unit = portion.unit,
                unitLabel = portion.label,
                gramsResolved = portion.grams(quantity),
                consumedAt = consumedAt,
                mealSlot = slot,
            )
        )
    }

    /**
     * Saves one of Claude's estimates as a reusable food (marked as an estimate) and logs it.
     * Later it shows up in search, so the same dish can be logged again without asking Claude.
     */
    suspend fun logEstimate(
        est: EstimatedItem, consumedAt: Long, slot: MealSlot, method: InputMethod = InputMethod.TEXT,
    ): Long = db.withTransaction {
        val existing = items.findByName(est.kind.name, est.name)?.takeIf { it.source == DataSource.AI_ESTIMATE }
        val itemId = existing?.id ?: items.insert(
            ItemEntity(kind = est.kind, name = est.name, source = DataSource.AI_ESTIMATE)
        )
        // A repeat estimate refreshes the stored values with the latest one.
        items.insertNutrients(est.per100g().map { (n, v) -> NutrientValueEntity(itemId, n.code, v) })
        val portion = est.portion()
        if (existing == null) {
            val base = if (est.kind == ItemKind.DRINK) PortionUnit.ML else PortionUnit.GRAM
            items.insertPortions(
                listOfNotNull(
                    PortionUnitEntity(itemId = itemId, unit = portion.unit, label = portion.label, gramsPerUnit = portion.gramsPerUnit, sortOrder = 0),
                    if (portion.unit != base) PortionUnitEntity(itemId = itemId, unit = base, label = base.label, gramsPerUnit = 1.0, sortOrder = 1) else null,
                )
            )
        }
        log(itemId, est.quantity, portion, consumedAt, slot, method)
    }

    /** Spacing warnings for eating something (any food) at [atMillis], before it has an item id. */
    suspend fun foodSpacingWarnings(atMillis: Long): List<String> = spacingWarningsFor(
        TimedItem(itemId = -1, kind = ItemKind.FOOD, isPlainWater = false, atMillis = atMillis, name = "This meal")
    )

    suspend fun deleteEntry(id: Long) = intake.delete(id)

    /** Puts back an entry removed with [deleteEntry], for the undo snackbar. */
    suspend fun restoreEntry(entry: IntakeEntryEntity) {
        intake.insert(entry)
    }

    // ---- Ratings and suggestions -----------------------------------------------------

    suspend fun rating(entryId: Long): RatingEntity? = db.ratings().forEntry(entryId)

    /** Sets (or with null [score], clears) how much an entry was liked. */
    suspend fun rate(entryId: Long, score: Int?, tags: Set<String>) {
        val entry = intake.get(entryId) ?: return
        db.withTransaction {
            db.ratings().deleteForEntry(entryId)
            if (score != null) {
                db.ratings().insert(
                    RatingEntity(intakeEntryId = entryId, itemId = entry.itemId, score = score, tags = tags.joinToString("|"), createdAt = System.currentTimeMillis())
                )
            }
        }
    }

    /** Liking per item from all ratings, recent ones counting more. */
    suspend fun preferences(): Map<Long, Double> {
        val now = System.currentTimeMillis()
        return db.ratings().all().groupBy { it.itemId }
            .mapNotNull { (id, rs) -> Preference.score(rs.map { it.score to it.createdAt }, now)?.let { id to it } }
            .toMap()
    }

    /** "What should I eat?" for the rest of [date], from today's gaps against [targets]. */
    suspend fun suggestions(date: LocalDate, targets: DailyTargets): List<Suggestion> {
        val bounds = LocalDay.boundsMillis(date, zone)
        val rows = intake.betweenOnce(bounds.first, bounds.last + 1)
        val perItem = items.allNutrients().groupBy { it.itemId }.mapValues { (_, vs) ->
            vs.mapNotNull { v -> Nutrient.fromCode(v.nutrientCode)?.let { it to v.amountPer100g } }.toMap()
        }
        val eaten = NutrientTotals.sum(rows.mapNotNull { r ->
            perItem[r.itemId]?.let { NutrientTotals.forGrams(it, r.gramsResolved) }
        })
        val portions = items.allPortions().groupBy { it.itemId }
        val prefs = preferences()
        val recent = items.loggedSince(System.currentTimeMillis() - 30 * BodyStats.DAY_MS).toSet()
        val candidates = items.loggableOnce().filter { !it.isPlainWater }.mapNotNull { item ->
            val ps = portions[item.id].orEmpty().map { Portion(it.unit, it.gramsPerUnit, it.label) }
            val portion = Recommender.normalPortion(ps) ?: return@mapNotNull null
            val per100 = perItem[item.id] ?: return@mapNotNull null
            Candidate(item.id, item.name, item.aliasList(), item.kind, portion, per100, prefs[item.id], item.id in recent)
        }
        return Recommender.suggest(candidates, eaten, Recommender.Goals.from(targets), potassiumGuard = meds.potassiumRaisingCount() > 0)
    }

    // ---- Spacing rules ---------------------------------------------------------------

    /** Messages for any spacing rule that logging [itemId] at [atMillis] would break. */
    suspend fun spacingWarnings(itemId: Long, atMillis: Long): List<String> {
        val item = items.get(itemId) ?: return emptyList()
        return spacingWarningsFor(TimedItem(item.id, item.kind, item.isPlainWater, atMillis, item.name))
    }

    private suspend fun spacingWarningsFor(proposed: TimedItem): List<String> {
        val atMillis = proposed.atMillis
        val rules = meds.spacingRules().map {
            SpacingRule(
                subjectItemId = it.subjectItemId,
                target = it.targetItemId?.let { id -> SpacingTarget.Item(id) } ?: SpacingTarget.AnyFood,
                minMinutes = it.minMinutes,
                onlyAfter = it.onlyAfter,
                reason = it.reason,
            )
        }
        if (rules.isEmpty()) return emptyList()
        val window = 24L * 60 * 60 * 1000
        val others = intake.betweenOnce(atMillis - window, atMillis + window).map {
            TimedItem(it.itemId, it.kind, it.isPlainWater, it.consumedAt, it.name)
        }
        return SpacingChecker.check(proposed, others, rules).map { it.message }.distinct()
    }

    // ---- Medicines -------------------------------------------------------------------

    @OptIn(ExperimentalCoroutinesApi::class)
    fun doses(date: LocalDate): Flow<List<DoseItem>> {
        val bounds = LocalDay.boundsMillis(date, zone)
        val dayBit = 1 shl (date.dayOfWeek.value - 1)
        return meds.activeSchedules().flatMapLatest { schedules ->
            meds.eventsBetween(bounds.first, bounds.last + 1).map { events ->
                schedules.filter { it.daysMask and dayBit != 0 }.flatMap { s ->
                    val item = items.get(s.itemId) ?: return@flatMap emptyList<DoseItem>()
                    s.times.split(',').filter { it.isNotBlank() }.map { t ->
                        val time = LocalTime.parse(t.trim())
                        val at = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                        DoseItem(s, item, at, time, events.firstOrNull { it.scheduleId == s.id && it.scheduledAt == at })
                    }
                }.sortedWith(compareBy({ it.scheduledAt }, { it.item.name }))
            }
        }
    }

    /**
     * Records a dose as taken: adds it to the timeline and counts down the pill count.
     * Returns any spacing warnings so the screen can show them.
     */
    suspend fun markTaken(dose: DoseItem, takenAt: Long): List<String> {
        val warnings = spacingWarnings(dose.item.id, takenAt)
        db.withTransaction {
            val portion = items.portions(dose.item.id).firstOrNull()
                ?.let { Portion(it.unit, it.gramsPerUnit, it.label) }
                ?: Portion(dose.schedule.form, 100.0)
            val entryId = log(dose.item.id, dose.schedule.dose, portion, takenAt, MealSlot.OTHER, InputMethod.REMINDER)
            meds.upsertEvent(
                DoseEventEntity(
                    id = dose.event?.id ?: 0,
                    scheduleId = dose.schedule.id,
                    scheduledAt = dose.scheduledAt,
                    status = DoseStatus.TAKEN,
                    takenAt = takenAt,
                    intakeEntryId = entryId,
                )
            )
            dose.schedule.pillCount?.let { count ->
                meds.updateSchedule(dose.schedule.copy(pillCount = (count - dose.schedule.dose.toInt()).coerceAtLeast(0)))
            }
        }
        return warnings
    }

    suspend fun markSkipped(dose: DoseItem) {
        meds.upsertEvent(
            DoseEventEntity(
                id = dose.event?.id ?: 0,
                scheduleId = dose.schedule.id,
                scheduledAt = dose.scheduledAt,
                status = DoseStatus.SKIPPED,
            )
        )
    }

    /** Reverts a dose to "due", removing its timeline entry and restoring the pill count. */
    suspend fun undoDose(dose: DoseItem) {
        val event = dose.event ?: return
        db.withTransaction {
            event.intakeEntryId?.let { intake.delete(it) }
            meds.deleteEvent(event.id)
            if (event.status == DoseStatus.TAKEN) {
                val current = meds.schedule(dose.schedule.id)
                current?.pillCount?.let { meds.updateSchedule(current.copy(pillCount = it + current.dose.toInt())) }
            }
        }
    }

    suspend fun activeSchedules(): List<MedicationScheduleEntity> = meds.activeSchedulesOnce()

    suspend fun schedule(id: Long): MedicationScheduleEntity? = meds.schedule(id)

    /** The dose due at [scheduledAt] for [scheduleId], with its current status. */
    suspend fun doseFor(scheduleId: Long, scheduledAt: Long): DoseItem? {
        val s = meds.schedule(scheduleId) ?: return null
        val item = items.get(s.itemId) ?: return null
        val time = java.time.Instant.ofEpochMilli(scheduledAt).atZone(zone).toLocalTime()
        return DoseItem(s, item, scheduledAt, time, meds.event(scheduleId, scheduledAt))
    }

    /** Minutes to wait before eating after taking [itemId] (30 for Thyronorm), or null. */
    suspend fun foodGapAfter(itemId: Long): Int? =
        meds.spacingRules().firstOrNull { it.subjectItemId == itemId && it.targetItemId == null && it.onlyAfter }?.minMinutes

    /** True if any food or drink other than water was logged in [fromMillis]..[toMillis]. */
    suspend fun hasFoodBetween(fromMillis: Long, toMillis: Long): Boolean =
        intake.betweenOnce(fromMillis, toMillis + 1).any {
            (it.kind == ItemKind.FOOD || it.kind == ItemKind.DRINK) && !it.isPlainWater
        }

    /**
     * Logs again everything eaten in [slot] on [from], at [atMillis]. Medicines are left out
     * because doses are recorded from the Medicines tab. Returns how many entries were added.
     */
    suspend fun repeatSlot(from: LocalDate, slot: MealSlot, atMillis: Long): Int {
        val bounds = LocalDay.boundsMillis(from, zone)
        val rows = intake.betweenOnce(bounds.first, bounds.last + 1)
            .filter { it.mealSlot == slot && it.kind != ItemKind.MEDICINE }
            .sortedBy { it.consumedAt }
        db.withTransaction {
            rows.forEach { r ->
                intake.insert(
                    IntakeEntryEntity(
                        itemId = r.itemId,
                        quantity = r.quantity,
                        unit = r.unit,
                        unitLabel = r.unitLabel,
                        gramsResolved = r.gramsResolved,
                        consumedAt = atMillis,
                        zoneId = zone.id,
                        mealSlot = slot,
                        inputMethod = InputMethod.RECENT,
                    )
                )
            }
        }
        return rows.size
    }

    suspend fun setPillCount(scheduleId: Long, count: Int?) {
        val s = meds.schedule(scheduleId) ?: return
        meds.updateSchedule(s.copy(pillCount = count))
    }
}
