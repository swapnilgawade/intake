package app.intake.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.intake.IntakeApplication
import app.intake.core.ClaudeMealEstimator
import app.intake.core.EstimateException
import app.intake.core.EstimatedItem
import app.intake.core.LocalDay
import app.intake.core.MealEstimate
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.NutrientTotals
import app.intake.core.Portion
import app.intake.data.ApiKeyStore
import app.intake.data.InputMethod
import app.intake.data.IntakeRepository
import app.intake.data.ItemEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The item being logged or edited, with everything the quantity sheet needs. */
data class Draft(
    val item: ItemEntity,
    val portions: List<Portion>,
    val per100g: Map<Nutrient, Double>,
    val portion: Portion,
    val quantity: Double,
    val slot: MealSlot,
    val consumedAt: Long,
    val warnings: List<String> = emptyList(),
    /** Set when changing an existing entry instead of logging a new one. */
    val editingEntryId: Long? = null,
    /** Liking 1 to 5 (null = unrated) and tags, shown when editing an entry. */
    val rating: Int? = null,
    val tags: Set<String> = emptySet(),
) {
    val totals: NutrientTotals get() = NutrientTotals.forGrams(per100g, portion.grams(quantity))
}

/** Claude's estimate for typed text, waiting for the user to confirm. */
data class EstimateReview(
    val text: String,
    val estimate: MealEstimate,
    val selected: Set<Int>,
    val slot: MealSlot,
    val consumedAt: Long,
    val warnings: List<String>,
    val method: InputMethod = InputMethod.TEXT,
) {
    val chosen: List<EstimatedItem> get() = estimate.items.filterIndexed { i, _ -> i in selected }
    val totals: NutrientTotals get() = NutrientTotals.sum(chosen.map { it.totals() })
}

sealed interface EstimateState {
    data object Idle : EstimateState
    data class Working(val text: String) : EstimateState
    data class Failed(val message: String) : EstimateState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class AddFoodViewModel(private val repo: IntakeRepository, private val keys: ApiKeyStore) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Search results, or recent items when the box is empty. */
    val results: StateFlow<List<ItemEntity>> = combine(
        _query.debounce(150),
        repo.loggableItems(),
        repo.recentItems(),
    ) { q, all, recent ->
        if (q.isBlank()) recent else repo.search(q, all)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _draft = MutableStateFlow<Draft?>(null)
    val draft: StateFlow<Draft?> = _draft.asStateFlow()

    private val _estimateState = MutableStateFlow<EstimateState>(EstimateState.Idle)
    val estimateState: StateFlow<EstimateState> = _estimateState.asStateFlow()

    private val _review = MutableStateFlow<EstimateReview?>(null)
    val review: StateFlow<EstimateReview?> = _review.asStateFlow()

    fun setQuery(q: String) {
        _query.value = q
        if (_estimateState.value is EstimateState.Failed) _estimateState.value = EstimateState.Idle
    }

    // ---- Logging from the catalogue ---------------------------------------------------

    fun select(item: ItemEntity) = viewModelScope.launch {
        val portions = repo.portions(item.id).map { Portion(it.unit, it.gramsPerUnit, it.label, it.userCalibrated) }
        if (portions.isEmpty()) return@launch
        val at = defaultAt()
        _draft.value = Draft(
            item = item,
            portions = portions,
            per100g = repo.nutrientsPer100g(item.id),
            portion = portions.first(),
            quantity = 1.0,
            slot = MealSlot.forTime(timeOf(at)),
            consumedAt = at,
            warnings = repo.spacingWarnings(item.id, at),
        )
    }

    /** Opens an existing entry for editing its quantity, portion, time and meal. */
    fun startEdit(entryId: Long) = viewModelScope.launch {
        val entry = repo.entry(entryId) ?: return@launch
        val item = repo.item(entry.itemId) ?: return@launch
        var portions = repo.portions(item.id).map { Portion(it.unit, it.gramsPerUnit, it.label, it.userCalibrated) }
        // Keep the entry's own portion selectable even if the food's units changed since.
        val current = portions.firstOrNull { it.unit == entry.unit && it.label == entry.unitLabel }
            ?: Portion(entry.unit, entry.gramsResolved / entry.quantity, entry.unitLabel).also { portions = listOf(it) + portions }
        _draft.value = Draft(
            item = item,
            portions = portions,
            per100g = repo.nutrientsPer100g(item.id),
            portion = current,
            quantity = entry.quantity,
            slot = entry.mealSlot,
            consumedAt = entry.consumedAt,
            editingEntryId = entry.id,
            rating = repo.rating(entry.id)?.score,
            tags = repo.rating(entry.id)?.tags?.split('|')?.filter { it.isNotBlank() }?.toSet().orEmpty(),
        )
    }

    /** Opens the quantity sheet for a suggested food. */
    fun selectById(itemId: Long) = viewModelScope.launch {
        repo.item(itemId)?.let { select(it).join() }
    }

    fun update(transform: (Draft) -> Draft) {
        _draft.value = _draft.value?.let(transform)
    }

    /** Changes the time and re-checks spacing rules (Thyronorm's 30 minutes). */
    fun setTime(time: LocalTime) = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        val at = sameDayAt(d.consumedAt, time)
        _draft.value = d.copy(consumedAt = at, slot = MealSlot.forTime(time), warnings = repo.spacingWarnings(d.item.id, at))
    }

    /** Moves the entry to another day, keeping its time of day. */
    fun setDate(date: LocalDate) = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        val at = onDate(d.consumedAt, date)
        _draft.value = d.copy(consumedAt = at, warnings = repo.spacingWarnings(d.item.id, at))
    }

    fun cancelDraft() {
        _draft.value = null
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        if (d.quantity <= 0) return@launch
        if (d.editingEntryId != null) {
            repo.updateEntry(d.editingEntryId, d.quantity, d.portion, d.consumedAt, d.slot)
            repo.rate(d.editingEntryId, d.rating, d.tags)
        } else {
            repo.log(
                itemId = d.item.id,
                quantity = d.quantity,
                portion = d.portion,
                consumedAt = d.consumedAt,
                slot = d.slot,
                method = if (_query.value.isBlank()) InputMethod.RECENT else InputMethod.SEARCH,
            )
        }
        _draft.value = null
        onSaved()
    }

    // ---- Typed meals estimated by Claude ----------------------------------------------

    val hasApiKey: Boolean get() = keys.hasKey

    fun estimate(text: String) {
        if (text.isBlank()) return
        runEstimate(text, InputMethod.TEXT) { it.estimate(text) }
    }

    /** Estimates a plate photo. [jpeg] is already downscaled; [note] is optional context from the user. */
    fun estimatePhoto(jpeg: ByteArray, note: String) {
        val label = if (note.isBlank()) "Plate photo" else "Plate photo: ${note.trim()}"
        runEstimate(label, InputMethod.PHOTO) { it.estimatePhoto(jpeg, note) }
    }

    fun photoFailed(message: String) {
        _estimateState.value = EstimateState.Failed(message)
    }

    private fun runEstimate(
        label: String,
        method: InputMethod,
        call: (ClaudeMealEstimator) -> MealEstimate,
    ) = viewModelScope.launch {
        val key = keys.apiKey
        if (key.isNullOrBlank()) {
            _estimateState.value = EstimateState.Failed("Add your Claude API key in Settings first.")
            return@launch
        }
        _estimateState.value = EstimateState.Working(label)
        try {
            val estimate = withContext(Dispatchers.IO) {
                ClaudeMealEstimator(key, keys.baseUrl).use(call)
            }
            val at = defaultAt()
            _review.value = EstimateReview(
                text = label,
                estimate = estimate,
                selected = estimate.items.indices.toSet(),
                slot = MealSlot.forTime(timeOf(at)),
                consumedAt = at,
                warnings = repo.foodSpacingWarnings(at),
                method = method,
            )
            _estimateState.value = EstimateState.Idle
        } catch (e: EstimateException) {
            _estimateState.value = EstimateState.Failed(e.message ?: "Estimate failed.")
        } catch (e: Exception) {
            _estimateState.value = EstimateState.Failed("Estimate failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun toggleEstimateItem(index: Int) {
        _review.value = _review.value?.let { r ->
            r.copy(selected = if (index in r.selected) r.selected - index else r.selected + index)
        }
    }

    fun setEstimateQuantity(index: Int, quantity: Double) {
        _review.value = _review.value?.let { r ->
            val items = r.estimate.items.mapIndexed { i, it -> if (i == index) it.scaledTo(quantity) else it }
            r.copy(estimate = r.estimate.copy(items = items))
        }
    }

    fun setReviewSlot(slot: MealSlot) {
        _review.value = _review.value?.copy(slot = slot)
    }

    fun setReviewTime(time: LocalTime) = viewModelScope.launch {
        val r = _review.value ?: return@launch
        val at = sameDayAt(r.consumedAt, time)
        _review.value = r.copy(consumedAt = at, slot = MealSlot.forTime(time), warnings = repo.foodSpacingWarnings(at))
    }

    fun setReviewDate(date: LocalDate) = viewModelScope.launch {
        val r = _review.value ?: return@launch
        val at = onDate(r.consumedAt, date)
        _review.value = r.copy(consumedAt = at, warnings = repo.foodSpacingWarnings(at))
    }

    fun cancelReview() {
        _review.value = null
    }

    fun saveReview(onSaved: () -> Unit) = viewModelScope.launch {
        val r = _review.value ?: return@launch
        r.chosen.forEach { repo.logEstimate(it, r.consumedAt, r.slot, r.method) }
        _review.value = null
        onSaved()
    }

    fun reset() {
        _query.value = ""
        _draft.value = null
        _review.value = null
        _estimateState.value = EstimateState.Idle
        logDate = null
    }

    /** The day new entries go on: the day shown on Today when logging was opened. */
    private var logDate: LocalDate? = null

    fun setLogDate(date: LocalDate?) {
        logDate = date
    }

    /** Now for today; the current clock time on that day for a past day. */
    private fun defaultAt(): Long {
        val date = logDate ?: return System.currentTimeMillis()
        if (date == LocalDate.now(LocalDay.DEFAULT_ZONE)) return System.currentTimeMillis()
        return date.atTime(LocalTime.now(LocalDay.DEFAULT_ZONE)).atZone(LocalDay.DEFAULT_ZONE).toInstant().toEpochMilli()
    }

    private fun timeOf(millis: Long): LocalTime = Instant.ofEpochMilli(millis).atZone(LocalDay.DEFAULT_ZONE).toLocalTime()

    private fun onDate(millis: Long, date: LocalDate): Long =
        date.atTime(timeOf(millis)).atZone(LocalDay.DEFAULT_ZONE).toInstant().toEpochMilli()

    private fun sameDayAt(millis: Long, time: LocalTime): Long {
        val date = Instant.ofEpochMilli(millis).atZone(LocalDay.DEFAULT_ZONE).toLocalDate()
        return date.atTime(time).atZone(LocalDay.DEFAULT_ZONE).toInstant().toEpochMilli()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as IntakeApplication
                AddFoodViewModel(app.repository, app.apiKeys)
            }
        }
    }
}
