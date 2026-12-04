package app.intake.ui.log

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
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
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.formatQuantity
import app.intake.data.ItemEntity
import app.intake.ui.formatNutrient
import app.intake.ui.formatTime
import app.intake.ui.theme.StatusColors
import java.time.Instant
import java.time.LocalTime
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodScreen(onDone: () -> Unit, vm: AddFoodViewModel = viewModel(factory = AddFoodViewModel.Factory)) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()

    val d = draft
    if (d != null) {
        BackHandler { vm.cancelDraft() }
        QuantitySheet(d, vm, onSaved = onDone)
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Log food or drink") },
                navigationIcon = { TextButton(onClick = onDone) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                label = { Text("Search, e.g. dal, roti, machli") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (query.isBlank()) {
                Text(
                    if (results.isEmpty()) "Your recent items will show here." else "Recent",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp),
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(results, key = { it.id }) { item ->
                    ResultRow(item) { vm.select(item) }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ResultRow(item: ItemEntity, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 12.dp)) {
        Text(item.name, style = MaterialTheme.typography.bodyLarge)
        val aliases = item.aliasList()
        if (aliases.isNotEmpty()) {
            Text(aliases.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuantitySheet(d: Draft, vm: AddFoodViewModel, onSaved: () -> Unit) {
    var qtyText by remember(d.item.id) { mutableStateOf(formatQuantity(d.quantity)) }
    var pickingTime by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(d.item.name) },
                navigationIcon = { TextButton(onClick = vm::cancelDraft) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("How much?", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    val q = (d.quantity - 0.5).coerceAtLeast(0.5)
                    qtyText = formatQuantity(q); vm.update { it.copy(quantity = q) }
                }) { Text("−") }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { t ->
                        qtyText = t
                        t.toDoubleOrNull()?.let { q -> vm.update { it.copy(quantity = q) } }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(96.dp).padding(horizontal = 8.dp),
                )
                OutlinedButton(onClick = {
                    val q = d.quantity + 0.5
                    qtyText = formatQuantity(q); vm.update { it.copy(quantity = q) }
                }) { Text("+") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                d.portions.forEach { p ->
                    val grams = if (p.gramsPerUnit == 1.0) "" else " (${p.gramsPerUnit.roundToInt()} g)"
                    FilterChip(
                        selected = p == d.portion,
                        onClick = { vm.update { it.copy(portion = p) } },
                        label = { Text(p.label + grams) },
                    )
                }
            }

            Text("When", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(d.consumedAt), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { pickingTime = true }) { Text("Change") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealSlot.entries.forEach { s ->
                    FilterChip(selected = s == d.slot, onClick = { vm.update { it.copy(slot = s) } }, label = { Text(s.label) })
                }
            }

            if (d.warnings.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = StatusColors.warn.copy(alpha = 0.15f))) {
                    Column(Modifier.padding(12.dp)) {
                        d.warnings.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    val t = d.totals
                    Text("${formatNutrient(t, Nutrient.ENERGY)} kcal", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Protein ${formatNutrient(t, Nutrient.PROTEIN)} g · Carbs ${formatNutrient(t, Nutrient.CARBS)} g · " +
                            "Fat ${formatNutrient(t, Nutrient.FAT)} g · Fibre ${formatNutrient(t, Nutrient.FIBRE)} g",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("Sodium ${formatNutrient(t, Nutrient.SODIUM)} mg", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${formatQuantity(d.portion.grams(d.quantity).roundToInt().toDouble())} g · Source: ${d.item.source.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(onClick = { vm.save(onSaved) }, enabled = d.quantity > 0, modifier = Modifier.fillMaxWidth()) {
                Text("Log it")
            }
        }
    }

    if (pickingTime) {
        val current = Instant.ofEpochMilli(d.consumedAt).atZone(LocalDay.DEFAULT_ZONE).toLocalTime()
        val state = rememberTimePickerState(initialHour = current.hour, initialMinute = current.minute)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.setTime(LocalTime.of(state.hour, state.minute))
                    pickingTime = false
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text("Cancel") } },
            text = { TimeInput(state = state) },
        )
    }
}
