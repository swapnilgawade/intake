package app.intake.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.intake.IntakeApplication
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.NutrientTotals
import app.intake.core.Portion
import app.intake.data.InputMethod
import app.intake.data.IntakeRepository
import app.intake.data.ItemEntity
import java.time.Instant
import java.time.LocalTime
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

/** The item being logged, with everything the quantity sheet needs. */
data class Draft(
    val item: ItemEntity,
    val portions: List<Portion>,
    val per100g: Map<Nutrient, Double>,
    val portion: Portion,
    val quantity: Double,
    val slot: MealSlot,
    val consumedAt: Long,
    val warnings: List<String> = emptyList(),
) {
    val totals: NutrientTotals get() = NutrientTotals.forGrams(per100g, portion.grams(quantity))
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class AddFoodViewModel(private val repo: IntakeRepository) : ViewModel() {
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

    fun setQuery(q: String) {
        _query.value = q
    }

    fun select(item: ItemEntity) = viewModelScope.launch {
        val portions = repo.portions(item.id).map { Portion(it.unit, it.gramsPerUnit, it.label, it.userCalibrated) }
        if (portions.isEmpty()) return@launch
        val now = System.currentTimeMillis()
        _draft.value = Draft(
            item = item,
            portions = portions,
            per100g = repo.nutrientsPer100g(item.id),
            portion = portions.first(),
            quantity = 1.0,
            slot = MealSlot.forTime(LocalTime.now(LocalDay.DEFAULT_ZONE)),
            consumedAt = now,
            warnings = repo.spacingWarnings(item.id, now),
        )
    }

    fun update(transform: (Draft) -> Draft) {
        _draft.value = _draft.value?.let(transform)
    }

    /** Changes the time and re-checks spacing rules (Thyronorm's 30 minutes). */
    fun setTime(time: LocalTime) = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        val date = Instant.ofEpochMilli(d.consumedAt).atZone(LocalDay.DEFAULT_ZONE).toLocalDate()
        val at = date.atTime(time).atZone(LocalDay.DEFAULT_ZONE).toInstant().toEpochMilli()
        _draft.value = d.copy(consumedAt = at, slot = MealSlot.forTime(time), warnings = repo.spacingWarnings(d.item.id, at))
    }

    fun cancelDraft() {
        _draft.value = null
    }

    fun save(onSaved: () -> Unit) = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        if (d.quantity <= 0) return@launch
        repo.log(
            itemId = d.item.id,
            quantity = d.quantity,
            portion = d.portion,
            consumedAt = d.consumedAt,
            slot = d.slot,
            method = if (_query.value.isBlank()) InputMethod.RECENT else InputMethod.SEARCH,
        )
        _draft.value = null
        onSaved()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { AddFoodViewModel((this[APPLICATION_KEY] as IntakeApplication).repository) }
        }
    }
}
