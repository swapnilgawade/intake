package app.intake.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import app.intake.IntakeApplication
import app.intake.core.DataSource
import app.intake.core.ItemKind
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Portion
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class QuickAdd(val label: String) { WATER("Water 250 ml"), CHAI("Chai"), COFFEE("Coffee") }

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val repo: IntakeRepository) : ViewModel() {
    private val _date = MutableStateFlow(LocalDate.now(LocalDay.DEFAULT_ZONE))
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    val day: StateFlow<DayLog?> = _date.flatMapLatest { repo.day(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Set after a delete so the screen can offer undo. */
    private val _lastDeleted = MutableStateFlow<IntakeEntryEntity?>(null)
    val lastDeleted: StateFlow<IntakeEntryEntity?> = _lastDeleted.asStateFlow()

    private val _warnings = MutableStateFlow<List<String>>(emptyList())
    val warnings: StateFlow<List<String>> = _warnings.asStateFlow()

    fun shiftDay(days: Long) {
        _date.value = _date.value.plusDays(days)
    }

    fun quickAdd(kind: QuickAdd) = viewModelScope.launch {
        val item = when (kind) {
            QuickAdd.WATER -> repo.findByName(ItemKind.DRINK, SeedLoader.WATER_NAME)
            QuickAdd.CHAI -> repo.findBySourceRef(DataSource.INDB.name, "ASC001")
            QuickAdd.COFFEE -> repo.findBySourceRef(DataSource.INDB.name, "ASC002")
        } ?: return@launch
        val p = repo.portions(item.id).first()
        val now = System.currentTimeMillis()
        _warnings.value = repo.spacingWarnings(item.id, now)
        repo.log(
            itemId = item.id,
            quantity = 1.0,
            portion = Portion(p.unit, p.gramsPerUnit, p.label),
            consumedAt = now,
            slot = MealSlot.forTime(LocalTime.now(LocalDay.DEFAULT_ZONE)),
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
            initializer { TodayViewModel((this[APPLICATION_KEY] as IntakeApplication).repository) }
        }
    }
}
