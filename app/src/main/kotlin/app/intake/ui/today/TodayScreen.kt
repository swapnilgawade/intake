package app.intake.ui.today

import androidx.compose.foundation.clickable
import app.intake.core.NutrientGrid
import app.intake.core.GridStatus
import app.intake.core.GridCell
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.intake.core.Liking
import app.intake.core.LocalDay
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.NutrientTotals
import app.intake.core.DailyTargets
import app.intake.core.ProvisionalTargets
import app.intake.core.TargetsEngine
import app.intake.data.DayLog
import app.intake.data.TimelineEntry
import app.intake.ui.formatNutrient
import app.intake.ui.formatQty
import app.intake.ui.formatTime
import app.intake.ui.formatDay
import app.intake.ui.DateDialog
import app.intake.ui.theme.StatusColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun TodayScreen(
    twoPane: Boolean,
    onAddFood: (LocalDate) -> Unit,
    onEditEntry: (Long) -> Unit,
    onLogItem: (Long, LocalDate) -> Unit,
    vm: TodayViewModel = viewModel(factory = TodayViewModel.Factory)) {
    val day by vm.day.collectAsStateWithLifecycle()
    val date by vm.date.collectAsStateWithLifecycle()
    val lastDeleted by vm.lastDeleted.collectAsStateWithLifecycle()
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    val repeatable by vm.repeatable.collectAsStateWithLifecycle()
    val repeated by vm.repeated.collectAsStateWithLifecycle()
    val bodySummary by vm.body.collectAsStateWithLifecycle()
    val targets = bodySummary?.targets ?: TargetsEngine.compute(null, null)
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()

    suggestions?.let { list ->
        AlertDialog(
            onDismissRequest = vm::closeSuggestions,
            title = { Text("What to eat next") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (list.isEmpty()) Text("You've met today's protein, fibre, calcium and potassium goals. Nothing to fill.")
                    list.forEach { s ->
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.candidate.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = { vm.closeSuggestions(); onLogItem(s.candidate.itemId, date) }) { Text("Log") }
                            }
                            Text(s.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        "Picked from foods that fill your biggest gaps without going over sodium or calories, favouring dishes you rated well.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = vm::closeSuggestions) { Text("Close") } },
        )
    }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(repeated) {
        repeated?.let {
            snackbar.showSnackbar(it, duration = SnackbarDuration.Short)
            vm.clearRepeated()
        }
    }

    LaunchedEffect(lastDeleted) {
        if (lastDeleted != null) {
            val result = snackbar.showSnackbar("Entry deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) vm.undoDelete() else vm.clearUndo()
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

    Scaffold(
        // The outer scaffold in MainActivity already handles system bar insets.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onAddFood(date) }) {
                Text(if (date == LocalDate.now(LocalDay.DEFAULT_ZONE)) "Log food or drink" else "Log for ${formatDay(date)}")
            }
        },
    ) { padding ->
        val log = day
        if (log == null) {
            Box(Modifier.padding(padding).fillMaxSize())
            return@Scaffold
        }
        if (twoPane) {
            Row(Modifier.padding(padding).fillMaxSize()) {
                Timeline(log, vm, onEditEntry, Modifier.weight(1f), header = { DayHeader(date, vm) })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Dashboard(log.totals, targets, onSuggest = { vm.suggest(targets) }, bodySummary?.activeKcalToday.takeIf { date == LocalDate.now(LocalDay.DEFAULT_ZONE) }, bodySummary?.muscleLossWarning == true)
                    Spacer(Modifier.height(12.dp))
                    QuickAddRow(vm)
                    RepeatRow(repeatable, vm)
                }
            }
        } else {
            Timeline(log, vm, onEditEntry, Modifier.padding(padding).fillMaxSize(), header = {
                DayHeader(date, vm)
                Dashboard(log.totals, targets, onSuggest = { vm.suggest(targets) }, bodySummary?.activeKcalToday.takeIf { date == LocalDate.now(LocalDay.DEFAULT_ZONE) }, bodySummary?.muscleLossWarning == true)
                Spacer(Modifier.height(8.dp))
                QuickAddRow(vm)
                RepeatRow(repeatable, vm)
            })
        }
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE, d MMM")

@Composable
private fun DayHeader(date: LocalDate, vm: TodayViewModel) {
    val today = LocalDate.now(LocalDay.DEFAULT_ZONE)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { vm.shiftDay(-1) }) { Text("‹") }
        var picking by remember { mutableStateOf(false) }
        Text(
            (if (date == today) "Today" else date.format(dayFormat)) + " ▾",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).clickable { picking = true },
        )
        if (picking) DateDialog(date, onDismiss = { picking = false }, onSet = { vm.setDate(it); picking = false })
        if (date != today) TextButton(onClick = { vm.setDate(today) }) { Text("Today") }
        if (date < today) TextButton(onClick = { vm.shiftDay(1) }) { Text("›") }
    }
}

@Composable
private fun Dashboard(totals: NutrientTotals, targets: DailyTargets, onSuggest: () -> Unit, exerciseKcal: Double?, muscleWarning: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            // Calories front and centre.
            val eaten = totals[Nutrient.ENERGY] ?: 0.0
            val target = targets.energyKcal
            val remaining = (target - eaten).roundToInt()
            Text("${eaten.roundToInt()} kcal", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (remaining >= 0) "$remaining kcal left of ${target.roundToInt()}" else "${-remaining} kcal over ${target.roundToInt()}",
                style = MaterialTheme.typography.bodyMedium,
            )
            exerciseKcal?.takeIf { it > 0 }?.let {
                Text("${it.roundToInt()} kcal burned in exercise today (watch)", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Bar((eaten / target).toFloat(), over = eaten > target)
            Spacer(Modifier.height(8.dp))
            // Near the top so it's visible without scrolling on the cover screen.
            Button(onClick = onSuggest, modifier = Modifier.fillMaxWidth()) { Text("What should I eat?") }
            Spacer(Modifier.height(12.dp))
            NutrientLine("Protein", totals, targets.forNutrient(Nutrient.PROTEIN)!!)
            NutrientLine("Fibre", totals, targets.forNutrient(Nutrient.FIBRE)!!)
            NutrientLine("Sodium", totals, targets.forNutrient(Nutrient.SODIUM)!!)
            NutrientLine("Water", totals, targets.forNutrient(Nutrient.WATER)!!)
            var showGrid by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { showGrid = !showGrid }, contentPadding = PaddingValues(0.dp)) {
                Text(if (showGrid) "Hide all nutrients ▴" else "All nutrients ▾")
            }
            if (showGrid) NutrientGridView(NutrientGrid.cells(totals, targets))
            Spacer(Modifier.height(4.dp))
            if (muscleWarning) {
                Text("Muscle mass is falling. See the Body tab.", style = MaterialTheme.typography.bodySmall, color = StatusColors.over)
            }
            Text(
                targets.basis + ". ≈ means some foods had no value.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NutrientLine(label: String, totals: NutrientTotals, target: ProvisionalTargets.Target) {
    val p = ProvisionalTargets.progress(totals, target)
    val color = when {
        !target.isLimit -> if (p >= 1.0) StatusColors.ok else MaterialTheme.colorScheme.primary
        p > 1.0 -> StatusColors.over
        target.aim?.let { aim -> (totals[target.nutrient] ?: 0.0) > aim } == true -> StatusColors.warn
        else -> StatusColors.ok
    }
    Column(Modifier.padding(vertical = 4.dp)) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                "${formatNutrient(totals, target.nutrient)} / ${target.amount.roundToInt()} ${target.nutrient.unit}" +
                    if (target.isLimit) " max" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Bar(p.toFloat(), over = target.isLimit && p > 1.0, color = color)
    }
}

@Composable
private fun Bar(progress: Float, over: Boolean, color: Color = MaterialTheme.colorScheme.primary) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = if (over) StatusColors.over else color,
    )
}

@Composable
private fun QuickAddRow(vm: TodayViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickAdd.entries.forEach { q -> AssistChip(onClick = { vm.quickAdd(q) }, label = { Text("+ ${q.label}") }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatRow(slots: List<Pair<MealSlot, Int>>, vm: TodayViewModel) {
    if (slots.isEmpty()) return
    Column(Modifier.padding(top = 8.dp)) {
        Text("Same as yesterday", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            slots.forEach { (slot, count) ->
                AssistChip(onClick = { vm.repeatYesterday(slot) }, label = { Text("↻ ${slot.label} ($count)") })
            }
        }
    }
}

@Composable
private fun Timeline(log: DayLog, vm: TodayViewModel, onEdit: (Long) -> Unit, modifier: Modifier, header: @Composable () -> Unit) {
    val bySlot = log.entries.groupBy { it.row.mealSlot }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp)) {
        item { Column { header() } }
        if (log.entries.isEmpty()) {
            item {
                Text(
                    "Nothing logged yet. Tap \"Log food or drink\" or a quick-add button. Tap any entry later to change it.",
                    Modifier.padding(vertical = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MealSlot.entries.forEach { slot ->
            val entries = bySlot[slot].orEmpty()
            if (entries.isNotEmpty()) {
                item(key = "slot-$slot") {
                    val kcal = entries.sumOf { it.totals[Nutrient.ENERGY] ?: 0.0 }.roundToInt()
                    Column {
                        Row(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                            Text(
                                if (slot == MealSlot.OTHER) "Medicines and other" else slot.label,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text("$kcal kcal", style = MaterialTheme.typography.titleMedium)
                        }
                        if (log.date < LocalDate.now(LocalDay.DEFAULT_ZONE) && slot != MealSlot.OTHER) {
                            TextButton(onClick = { vm.repeatToToday(slot) }) { Text("↻ Log this ${slot.label.lowercase()} again today") }
                        }
                    }
                }
                items(entries, key = { it.row.id }) { entry -> EntryLine(entry, onEdit = { onEdit(entry.row.id) }, onDelete = { vm.delete(entry.row.id) }) }
            }
        }
    }
}

@Composable
private fun EntryLine(e: TimelineEntry, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(e.row.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${formatQty(e.row.quantity, e.row.unitLabel)} · ${formatTime(e.row.consumedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        e.row.ratingScore?.let { Liking.of(it) }?.let { Text(it.emoji, Modifier.padding(end = 8.dp)) }
        e.totals[Nutrient.ENERGY]?.let { Text("${it.roundToInt()} kcal", style = MaterialTheme.typography.bodyMedium) }
        TextButton(onClick = onDelete) { Text("✕") }
    }
}

@Composable
private fun NutrientGridView(cells: List<GridCell>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        cells.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { GridCellView(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(StatusColors.ok, "on track")
            Legend(MaterialTheme.colorScheme.primary, "under")
            Legend(StatusColors.warn, "near limit")
            Legend(StatusColors.over, "over")
        }
        Text(
            "Vitamins and minerals use ICMR-NIN 2020 daily needs for men. Potassium is shown for information only. " +
                "Many Claude estimates don't include micronutrients, so those totals can read low.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GridCellView(c: GridCell, modifier: Modifier) {
    val color = when (c.status) {
        GridStatus.ON_TRACK -> StatusColors.ok
        GridStatus.UNDER -> MaterialTheme.colorScheme.primary
        GridStatus.NEAR_LIMIT -> StatusColors.warn
        GridStatus.OVER -> StatusColors.over
        GridStatus.INFO, GridStatus.NO_DATA -> MaterialTheme.colorScheme.outline
    }
    Column(
        modifier
            .background(color.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        Row {
            Text(c.nutrient.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(
                c.percent?.let { "${if (c.partial) "≈" else ""}$it%" } ?: "–",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
        val amount = c.amount?.let { formatAmount(it) } ?: "–"
        Text(
            "$amount / ${formatAmount(c.target)} ${c.nutrient.unit}${if (c.isLimit) " max" else ""}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { ((c.percent ?: 0) / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = color,
        )
    }
}

private fun formatAmount(v: Double): String = when {
    v >= 100 -> v.roundToInt().toString()
    v >= 10 -> String.format(java.util.Locale.ROOT, "%.0f", v)
    else -> String.format(java.util.Locale.ROOT, "%.1f", v)
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(4.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
