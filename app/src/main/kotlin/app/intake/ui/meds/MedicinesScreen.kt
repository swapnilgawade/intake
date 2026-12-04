package app.intake.ui.meds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.intake.core.formatQuantity
import app.intake.data.DoseItem
import app.intake.data.DoseStatus
import app.intake.ui.formatTime
import app.intake.ui.theme.StatusColors

@Composable
fun MedicinesScreen(vm: MedicinesViewModel = viewModel(factory = MedicinesViewModel.Factory)) {
    val doses by vm.doses.collectAsStateWithLifecycle()
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    var editingPills by remember { mutableStateOf<DoseItem?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Today's doses", style = MaterialTheme.typography.titleLarge)
            val taken = doses.count { it.event?.status == DoseStatus.TAKEN }
            Text("$taken of ${doses.size} taken", style = MaterialTheme.typography.bodyMedium)
        }
        items(doses, key = { "${it.schedule.id}-${it.scheduledAt}" }) { dose ->
            DoseCard(
                dose,
                onTaken = { vm.taken(dose) },
                onSkip = { vm.skipped(dose) },
                onUndo = { vm.undo(dose) },
                onEditPills = { editingPills = dose },
            )
        }
        item {
            Text(
                "Reminders only record what you take. They never replace your doctor's instructions, " +
                    "and the app never suggests starting, stopping or changing a dose.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (warnings.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = vm::clearWarnings,
            confirmButton = { TextButton(onClick = vm::clearWarnings) { Text("OK") } },
            title = { Text("Logged, with a heads-up") },
            text = { Text(warnings.joinToString("\n\n")) },
        )
    }

    editingPills?.let { dose ->
        var text by remember(dose.schedule.id) { mutableStateOf(dose.schedule.pillCount?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { editingPills = null },
            title = { Text("Pills left: ${dose.item.name}") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit) },
                    label = { Text("Count (leave empty to stop tracking)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setPillCount(dose, text.toIntOrNull())
                    editingPills = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingPills = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DoseCard(dose: DoseItem, onTaken: () -> Unit, onSkip: () -> Unit, onUndo: () -> Unit, onEditPills: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val strength = dose.item.strength?.let { " · $it" } ?: ""
                    Text(dose.item.name + strength, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${formatTime(dose.scheduledAt)} · ${formatQuantity(dose.schedule.dose)} ${dose.schedule.form.display(dose.schedule.dose)} · " +
                            dose.schedule.foodRelation.label,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                when (dose.event?.status) {
                    DoseStatus.TAKEN -> Text("Taken ${dose.event.takenAt?.let(::formatTime) ?: ""}", color = StatusColors.ok)
                    DoseStatus.SKIPPED -> Text("Skipped", color = StatusColors.warn)
                    DoseStatus.MISSED -> Text("Missed", color = StatusColors.over)
                    null -> {}
                }
            }
            dose.item.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val pills = dose.schedule.pillCount
            val days = pills?.let { (it / dose.schedule.dose / dose.schedule.times.split(',').size).toInt() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        pills == null -> "Refill tracking off"
                        days != null && days <= dose.schedule.refillAlertDays -> "$pills left, about $days days. Time to refill."
                        else -> "$pills left"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (days != null && days <= dose.schedule.refillAlertDays) StatusColors.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEditPills) { Text("Set pills") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dose.event == null) {
                    Button(onClick = onTaken) { Text("Taken") }
                    OutlinedButton(onClick = onSkip) { Text("Skip") }
                } else {
                    TextButton(onClick = onUndo) { Text("Undo") }
                }
            }
        }
    }
}
