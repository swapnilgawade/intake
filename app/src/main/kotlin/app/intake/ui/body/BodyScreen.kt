package app.intake.ui.body

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.intake.core.BodyStats
import app.intake.core.Nutrient
import app.intake.core.Reading
import app.intake.data.BodyMeasurementEntity
import app.intake.data.BodySummary
import app.intake.data.MeasurementSource
import app.intake.data.MeasurementType
import app.intake.ui.formatNutrient
import app.intake.ui.theme.StatusColors
import java.time.Instant
import java.time.format.DateTimeFormatter
import app.intake.core.LocalDay
import kotlin.math.roundToInt

private val dateTime = DateTimeFormatter.ofPattern("d MMM, h:mm a")
private fun fmtDateTime(ms: Long) = Instant.ofEpochMilli(ms).atZone(LocalDay.DEFAULT_ZONE).format(dateTime)
private fun fmt1(v: Double) = "%.1f".format(java.util.Locale.ROOT, v)

@Composable
fun BodyScreen(vm: BodyViewModel = viewModel(factory = BodyViewModel.Factory)) {
    val summary by vm.summary.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val syncMessage by vm.syncMessage.collectAsStateWithLifecycle()
    val connected by vm.connected.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.refreshPermissions(syncIfConnected = true)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }) { Text("Add reading") } },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Body", style = MaterialTheme.typography.titleLarge) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Galaxy Watch7 via Health Connect", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (connected) "Connected. Weight, body fat, BMR, blood pressure, steps and exercise calories sync when you open the app."
                            else "Connect to read weight, body fat, BMR, blood pressure, steps and exercise calories that Samsung Health shares.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        syncMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (vm.sync.isAvailable) {
                                if (connected) Button(onClick = { vm.syncNow() }) { Text("Sync now") }
                                OutlinedButton(onClick = { permissionLauncher.launch(vm.sync.permissions) }) {
                                    Text(if (connected) "Permissions" else "Connect")
                                }
                            } else {
                                Text("Health Connect isn't available or needs an update.", color = StatusColors.warn)
                            }
                        }
                        Text(
                            "Samsung Health doesn't share skeletal muscle mass with other apps, so add it with \"Add reading\" " +
                                "after each body composition check. In Samsung Health, turn on Health Connect sync if data doesn't appear.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val s = summary
            if (s != null) {
                if (s.muscleLossWarning) item { MuscleWarning() }
                item { TargetsCard(s) }
                item { StatsCard(s) }
                if (s.weight.size >= 2) item { TrendCard("Weight, last 60 days (kg)", s.weight) }
                item { BpCard(s, sodium = today?.totals?.let { formatNutrient(it, Nutrient.SODIUM) }, potassium = today?.totals?.let { formatNutrient(it, Nutrient.POTASSIUM) }) }
            }
            if (recent.isNotEmpty()) {
                item { Text("Recent readings", style = MaterialTheme.typography.titleMedium) }
                items(recent, key = { it.id }) { r -> ReadingRow(r, onDelete = { vm.delete(r.id) }) }
            }
        }
    }

    if (adding) AddReadingDialog(
        onDismiss = { adding = false },
        onSave = { w, f, m, sys, dia, p ->
            vm.addManual(System.currentTimeMillis(), w, f, m, sys, dia, p)
            adding = false
        },
    )
}

@Composable
private fun MuscleWarning() {
    Card(colors = CardDefaults.cardColors(containerColor = StatusColors.over.copy(alpha = 0.12f))) {
        Text(
            "Skeletal muscle is down more than 0.5 kg over 4 weeks while weight is falling. Protein and the calorie " +
                "deficit should be reviewed. Consider raising protein and talking to your doctor or dietitian.",
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TargetsCard(s: BodySummary) {
    val t = s.targets
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Daily targets", style = MaterialTheme.typography.titleMedium)
            Text("${t.energyKcal.roundToInt()} kcal · protein ${t.proteinG.roundToInt()} g · fibre ${t.fibreG.roundToInt()} g · water ${t.waterMl.roundToInt()} ml")
            Text("Sodium under ${t.sodiumCapMg.roundToInt()} mg (aim ${t.sodiumAimMg.roundToInt()} mg)")
            Text(t.basis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            s.bmrLatest?.let {
                Text("Watch BMR ${it.roundToInt()} kcal/day, shown for comparison only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Estimates, not medical advice.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatsCard(s: BodySummary) {
    val now = System.currentTimeMillis()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Weight", s.weightAvg?.let { "${fmt1(it)} kg" }, BodyStats.fourWeekChange(s.weight, now)?.let { "${signed(it)} kg in 4 weeks" })
            Stat("Body fat", s.bodyFatAvg?.let { "${fmt1(it)} %" }, BodyStats.fourWeekChange(s.bodyFat, now)?.let { "${signed(it)} % in 4 weeks" })
            Stat("Skeletal muscle", s.muscleAvg?.let { "${fmt1(it)} kg" }, BodyStats.fourWeekChange(s.muscle, now)?.let { "${signed(it)} kg in 4 weeks" })
            Stat("Today", listOfNotNull(
                s.stepsToday?.let { "${it.roundToInt()} steps" },
                s.activeKcalToday?.let { "${it.roundToInt()} kcal exercise" },
            ).joinToString(" · ").ifBlank { null }, null)
            Text("Values are 7-day averages so one salty dinner doesn't move them.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun signed(v: Double) = (if (v > 0) "+" else "") + fmt1(v)

@Composable
private fun Stat(label: String, value: String?, change: String?) {
    Row {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Column {
            Text(value ?: "No data yet", style = MaterialTheme.typography.bodyLarge)
            change?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun TrendCard(title: String, readings: List<Reading>) {
    val color = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val min = readings.minOf { it.value }
            val max = readings.maxOf { it.value }
            Text("${fmt1(min)} to ${fmt1(max)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(Modifier.fillMaxWidth().height(96.dp).padding(top = 8.dp)) {
                val t0 = readings.first().atMillis
                val span = (readings.last().atMillis - t0).coerceAtLeast(1)
                val range = (max - min).takeIf { it > 0 } ?: 1.0
                val path = Path()
                readings.forEachIndexed { i, r ->
                    val x = (r.atMillis - t0).toFloat() / span * size.width
                    val y = size.height - ((r.value - min) / range).toFloat() * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3.dp.toPx()))
                readings.lastOrNull()?.let {
                    drawCircle(color, 4.dp.toPx(), Offset(size.width, size.height - ((it.value - min) / range).toFloat() * size.height))
                }
            }
        }
    }
}

@Composable
private fun BpCard(s: BodySummary, sodium: String?, potassium: String?) {
    val now = System.currentTimeMillis()
    val week = s.bp.filter { it.atMillis > now - 7 * BodyStats.DAY_MS }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Blood pressure", style = MaterialTheme.typography.titleMedium)
            val latest = s.latestBp
            if (latest == null) {
                Text("No readings yet. Add cuff readings with \"Add reading\", or measure with the watch.")
            } else {
                val high = latest.systolic >= 130 || latest.diastolic >= 80
                Text(
                    "${latest.systolic.roundToInt()}/${latest.diastolic.roundToInt()} mmHg",
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (high) StatusColors.warn else MaterialTheme.colorScheme.onSurface,
                )
                Text(fmtDateTime(latest.atMillis), style = MaterialTheme.typography.bodySmall)
                if (week.size > 1) {
                    Text("7-day average ${week.map { it.systolic }.average().roundToInt()}/${week.map { it.diastolic }.average().roundToInt()} (${week.size} readings)")
                }
            }
            Text("Today: sodium ${sodium ?: "0"} mg · potassium ${potassium ?: "0"} mg", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Cuff readings are more reliable than the watch for medical decisions. Recalibrate the watch every 4 weeks.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReadingRow(r: BodyMeasurementEntity, onDelete: () -> Unit) {
    val (label, unit) = when (r.type) {
        MeasurementType.WEIGHT -> "Weight" to "kg"
        MeasurementType.BODY_FAT_PCT -> "Body fat" to "%"
        MeasurementType.SKELETAL_MUSCLE_KG -> "Skeletal muscle" to "kg"
        MeasurementType.BP_SYSTOLIC -> "BP systolic" to "mmHg"
        MeasurementType.BP_DIASTOLIC -> "BP diastolic" to "mmHg"
        MeasurementType.PULSE -> "Pulse" to "bpm"
        MeasurementType.BMR -> "BMR" to "kcal/day"
        MeasurementType.HEIGHT_CM -> "Height" to "cm"
        MeasurementType.BODY_WATER -> "Body water" to "L"
        MeasurementType.ACTIVE_KCAL -> "Exercise" to "kcal"
        MeasurementType.STEPS -> "Steps" to ""
    }
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("$label ${fmt1(r.value)} $unit", style = MaterialTheme.typography.bodyMedium)
            Text(
                "${fmtDateTime(r.measuredAt)} · ${if (r.source == MeasurementSource.MANUAL) "manual" else "watch"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Synced readings come back on the next sync, so only manual ones can be deleted.
        if (r.source == MeasurementSource.MANUAL) TextButton(onClick = onDelete) { Text("✕") }
    }
}

@Composable
private fun AddReadingDialog(
    onDismiss: () -> Unit,
    onSave: (Double?, Double?, Double?, Double?, Double?, Double?) -> Unit,
) {
    var weight by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var muscle by remember { mutableStateOf("") }
    var sys by remember { mutableStateOf("") }
    var dia by remember { mutableStateOf("") }
    var pulse by remember { mutableStateOf("") }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val bpIncomplete = (num(sys) == null) != (num(dia) == null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add reading") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Fill in only what you measured.", style = MaterialTheme.typography.bodySmall)
                NumberField("Weight (kg)", weight) { weight = it }
                NumberField("Body fat (%)", fat) { fat = it }
                NumberField("Skeletal muscle (kg)", muscle) { muscle = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { NumberField("BP systolic", sys) { sys = it } }
                    Box(Modifier.weight(1f)) { NumberField("diastolic", dia) { dia = it } }
                }
                NumberField("Pulse (bpm)", pulse) { pulse = it }
                if (bpIncomplete) Text("Enter both blood pressure numbers.", color = StatusColors.warn)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !bpIncomplete && listOf(weight, fat, muscle, sys, pulse).any { num(it) != null },
                onClick = { onSave(num(weight), num(fat), num(muscle), num(sys), num(dia), num(pulse)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
