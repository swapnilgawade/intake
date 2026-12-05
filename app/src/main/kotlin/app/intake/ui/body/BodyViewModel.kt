package app.intake.ui.body

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.intake.IntakeApplication
import app.intake.core.LocalDay
import app.intake.data.BodyMeasurementEntity
import app.intake.data.BodyRepository
import app.intake.data.BodySummary
import app.intake.data.DayLog
import app.intake.data.IntakeRepository
import app.intake.health.HealthConnectSync
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BodyViewModel(
    private val body: BodyRepository,
    repo: IntakeRepository,
    val sync: HealthConnectSync,
) : ViewModel() {
    val summary: StateFlow<BodySummary?> = body.summary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val recent: StateFlow<List<BodyMeasurementEntity>> = body.recentReadings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Today's food, for sodium and potassium beside blood pressure. */
    val today: StateFlow<DayLog?> = repo.day(LocalDate.now(LocalDay.DEFAULT_ZONE))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _connected = MutableStateFlow(false)
    /** True once at least one Health Connect read permission is granted. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    init {
        refreshPermissions(syncIfConnected = true)
    }

    fun refreshPermissions(syncIfConnected: Boolean = false) = viewModelScope.launch {
        val granted = runCatching { sync.grantedPermissions() }.getOrDefault(emptySet())
        _connected.value = granted.isNotEmpty()
        if (syncIfConnected && granted.isNotEmpty()) syncNow()
    }

    fun syncNow() = viewModelScope.launch {
        _syncMessage.value = "Syncing…"
        _syncMessage.value = when (val r = sync.sync()) {
            is HealthConnectSync.Result.Synced -> "Synced. ${r.readings} readings checked from the last 30 days."
            HealthConnectSync.Result.NoPermission -> "Health Connect access is off. Tap Connect to allow it."
            HealthConnectSync.Result.NotAvailable -> "Health Connect isn't available on this phone."
            HealthConnectSync.Result.NeedsUpdate -> "Update Health Connect from the Play Store, then try again."
            is HealthConnectSync.Result.Failed -> "Sync failed: ${r.message}"
        }
    }

    fun addManual(
        atMillis: Long,
        weight: Double?,
        fat: Double?,
        muscle: Double?,
        sys: Double?,
        dia: Double?,
        pulse: Double?,
    ) = viewModelScope.launch {
        body.addManual(atMillis, weight, fat, muscle, sys, dia, pulse)
    }

    fun delete(id: Long) = viewModelScope.launch { body.delete(id) }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as IntakeApplication
                BodyViewModel(app.body, app.repository, app.healthSync)
            }
        }
    }
}
