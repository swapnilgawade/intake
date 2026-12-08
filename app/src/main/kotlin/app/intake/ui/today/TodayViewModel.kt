package app.intake.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import app.intake.IntakeApplication
import app.intake.core.DailyTargets
import app.intake.core.DataSource
import app.intake.core.Suggestion
import app.intake.core.ItemKind
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Portion
import app.intake.data.BodyRepository
import app.intake.data.BodySummary
import app.intake.data.DayLog
import app.intake.data.InputMethod
import app.intake.data.IntakeEntryEntity
import app.intake.data.IntakeRepository
import app.intake.data.SeedLoader
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class QuickAdd(val label: String) { WATER("Water 250 ml"), CHAI("Chai"), COFFEE("Coffee") }

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val repo: IntakeRepository, body: BodyRepository) : ViewModel() {
    private val _date = MutableStateFlow(LocalDate.now(LocalDay.DEFAULT_ZONE))
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    val day: StateFlow<DayLog?> = _date.flatMapLatest { repo.day(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Targets and today's activity from body data (provisional until body fat is known). */
    val body: StateFlow<BodySummary?> = body.summary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Yesterday relative to the day being viewed, for "same as yesterday". */
    private val previousDay: StateFlow<DayLog?> = _date.flatMapLatest { repo.day(it.minusDays(1)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Meals eaten yesterday that are still empty today, with how many items each had.
     * Only offered when looking at today.
     */
    val repeatable: StateFlow<List<Pair<MealSlot, Int>>> = combine(_date, day, previousDay) { date, today, prev ->
        if (date != LocalDate.now(LocalDay.DEFAULT_ZONE) || today == null || prev == null) return@combine emptyList<Pair<MealSlot, Int>>()
        val filled = today.entries.filter { it.row.kind != ItemKind.MEDICINE }.map { it.row.mealSlot }.toSet()
        prev.entries.filter { it.row.kind != ItemKind.MEDICINE && it.row.mealSlot != MealSlot.OTHER }
            .groupBy { it.row.mealSlot }
            .filterKeys { it !in filled }
            .toSortedMap()
            .map { (slot, entries) -> slot to entries.size }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _repeated = MutableStateFlow<String?>(null)
    /** A short confirmation after repeating a meal, for the snackbar. */
    val repeated: StateFlow<String?> = _repeated.asStateFlow()

    /** Logs [slot] from the day before the viewed one again, now. */
    fun repeatYesterday(slot: MealSlot) = viewModelScope.launch {
        val n = repo.repeatSlot(_date.value.minusDays(1), slot, System.currentTimeMillis())
        _repeated.value = "Logged yesterday's ${slot.label.lowercase()} again ($n ${if (n == 1) "item" else "items"}). Tap an item to adjust it."
    }

    /** Logs [slot] from the viewed (past) day again, today, now. */
    fun repeatToToday(slot: MealSlot) = viewModelScope.launch {
        val n = repo.repeatSlot(_date.value, slot, System.currentTimeMillis())
        _repeated.value = "Added this ${slot.label.lowercase()} to today ($n ${if (n == 1) "item" else "items"})."
    }

    private val _suggestions = MutableStateFlow<List<Suggestion>?>(null)
    /** Null when the panel is closed; empty when there's nothing left to fill. */
    val suggestions: StateFlow<List<Suggestion>?> = _suggestions.asStateFlow()

    fun suggest(targets: DailyTargets) = viewModelScope.launch {
        _suggestions.value = repo.suggestions(_date.value, targets)
    }

    fun closeSuggestions() {
        _suggestions.value = null
    }

    fun clearRepeated() {
        _repeated.value = null
    }

    /** Set after a delete so the screen can offer undo. */
    private val _lastDeleted = MutableStateFlow<IntakeEntryEntity?>(null)
    val lastDeleted: StateFlow<IntakeEntryEntity?> = _lastDeleted.asStateFlow()

    private val _warnings = MutableStateFlow<List<String>>(emptyList())
    val warnings: StateFlow<List<String>> = _warnings.asStateFlow()

    fun shiftDay(days: Long) {
        setDate(_date.value.plusDays(days))
    }

    fun setDate(date: LocalDate) {
        val today = LocalDate.now(LocalDay.DEFAULT_ZONE)
        _date.value = if (date.isAfter(today)) today else date
    }

    fun quickAdd(kind: QuickAdd) = viewModelScope.launch {
        val item = when (kind) {
            QuickAdd.WATER -> repo.findByName(ItemKind.DRINK, SeedLoader.WATER_NAME)
            QuickAdd.CHAI -> repo.findBySourceRef(DataSource.INDB.name, "ASC001")
            QuickAdd.COFFEE -> repo.findBySourceRef(DataSource.INDB.name, "ASC002")
        } ?: return@launch
        val p = repo.portions(item.id).first()
        // On a past day, log at the current clock time on that day.
        val date = _date.value
        val now = if (date == LocalDate.now(LocalDay.DEFAULT_ZONE)) System.currentTimeMillis()
        else date.atTime(LocalTime.now(LocalDay.DEFAULT_ZONE)).atZone(LocalDay.DEFAULT_ZONE).toInstant().toEpochMilli()
        _warnings.value = repo.spacingWarnings(item.id, now)
        repo.log(
            itemId = item.id,
            quantity = 1.0,
            portion = Portion(p.unit, p.gramsPerUnit, p.label),
            consumedAt = now,
            slot = MealSlot.forTime(java.time.Instant.ofEpochMilli(now).atZone(LocalDay.DEFAULT_ZONE).toLocalTime()),
            method = InputMethod.QUICK_ADD,
        )
    }

    fun delete(entryId: Long) = viewModelScope.launch {
        _lastDeleted.value = repo.entry(entryId)
        repo.deleteEntry(entryId)
    }

    fun undoDelete() = viewModelScope.launch {
        _lastDeleted.value?.let { repo.restoreEntry(it) }
        _lastDeleted.value = null
    }

    fun clearUndo() {
        _lastDeleted.value = null
    }

    fun clearWarnings() {
        _warnings.value = emptyList()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as IntakeApplication
                TodayViewModel(app.repository, app.body)
            }
        }
    }
}
