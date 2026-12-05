package app.intake.ui.meds

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.intake.IntakeApplication
import app.intake.core.LocalDay
import app.intake.data.DoseItem
import app.intake.data.IntakeRepository
import app.intake.reminders.DoseActions
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MedicinesViewModel(private val app: IntakeApplication, private val repo: IntakeRepository) : ViewModel() {
    val doses: StateFlow<List<DoseItem>> = repo.doses(LocalDate.now(LocalDay.DEFAULT_ZONE))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _warnings = MutableStateFlow<List<String>>(emptyList())
    val warnings: StateFlow<List<String>> = _warnings.asStateFlow()

    fun taken(dose: DoseItem) = viewModelScope.launch {
        _warnings.value = DoseActions.taken(app, repo, dose)
    }

    fun skipped(dose: DoseItem) = viewModelScope.launch { DoseActions.skipped(app, repo, dose) }

    fun undo(dose: DoseItem) = viewModelScope.launch { repo.undoDose(dose) }

    fun setPillCount(dose: DoseItem, count: Int?) = viewModelScope.launch { repo.setPillCount(dose.schedule.id, count) }

    fun clearWarnings() {
        _warnings.value = emptyList()
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as IntakeApplication
                MedicinesViewModel(app, app.repository)
            }
        }
    }
}
