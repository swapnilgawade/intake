package app.intake.ui.log

import android.content.ActivityNotFoundException
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import app.intake.core.PortionUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import app.intake.core.DataSource
import app.intake.core.Liking
import app.intake.core.LocalDay
import app.intake.core.RATING_TAGS
import app.intake.core.MealSlot
import app.intake.core.Nutrient
import app.intake.core.formatQuantity
import app.intake.data.ItemEntity
import app.intake.ui.formatNutrient
import app.intake.ui.formatTime
import app.intake.ui.formatDay
import app.intake.ui.DateDialog
import java.time.LocalDate
import app.intake.ui.theme.StatusColors
import java.time.Instant
import java.time.LocalTime
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodScreen(
    onDone: () -> Unit,
    editEntryId: Long? = null,
    preselectItemId: Long? = null,
    /** The day to log on; null means today. */
    forDate: LocalDate? = null,
    vm: AddFoodViewModel = viewModel(factory = AddFoodViewModel.Factory),
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val estimateState by vm.estimateState.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
    // The view model outlives this screen, so start fresh each time it opens.
    DisposableEffect(Unit) { onDispose { vm.reset() } }

    if (editEntryId != null) {
        LaunchedEffect(editEntryId) { vm.startEdit(editEntryId) }
        val d = draft
        BackHandler { vm.cancelDraft(); onDone() }
        if (d == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            QuantitySheet(d, vm, onSaved = onDone, onBack = { vm.cancelDraft(); onDone() })
        }
        return
    }

    if (preselectItemId != null) {
        LaunchedEffect(preselectItemId) { vm.setLogDate(forDate); vm.selectById(preselectItemId) }
        val d = draft
        BackHandler { vm.cancelDraft(); onDone() }
        if (d == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            QuantitySheet(d, vm, onSaved = onDone, onBack = { vm.cancelDraft(); onDone() })
        }
        return
    }

    val d = draft
    if (d != null) {
        BackHandler { vm.cancelDraft() }
        QuantitySheet(d, vm, onSaved = onDone, onBack = vm::cancelDraft)
        return
    }

    val r = review
    if (r != null) {
        BackHandler { vm.cancelReview() }
        EstimateReviewScreen(r, vm, onSaved = onDone)
        return
    }

    LaunchedEffect(forDate) { vm.setLogDate(forDate) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var captureUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingPhoto by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pendingPhoto = captureUri
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pendingPhoto = uri
    }
    pendingPhoto?.let { uri ->
        PhotoNoteDialog(
            uri = uri,
            onDismiss = { pendingPhoto = null; PhotoInput.clear(context) },
            onEstimate = { note ->
                pendingPhoto = null
                scope.launch {
                    try {
                        val jpeg = PhotoInput.loadJpeg(context, uri)
                        PhotoInput.clear(context)
                        vm.estimatePhoto(jpeg, note)
                    } catch (e: Exception) {
                        vm.photoFailed("Couldn't read that photo: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val today = LocalDate.now(LocalDay.DEFAULT_ZONE)
                    Text(if (forDate == null || forDate == today) "Log food or drink" else "Log for ${formatDay(forDate)}")
                },
                navigationIcon = { TextButton(onClick = onDone) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                label = { Text("Search or describe, e.g. 2 roti and 1 katori dal") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (query.isNotBlank()) {
                EstimateCard(query, estimateState, onClick = { vm.estimate(query) })
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val working = estimateState is EstimateState.Working
                    OutlinedButton(
                        enabled = !working,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val uri = PhotoInput.newCaptureUri(context)
                            captureUri = uri
                            try {
                                takePicture.launch(uri)
                            } catch (e: ActivityNotFoundException) {
                                vm.photoFailed("No camera app found. Pick a photo from the gallery instead.")
                            }
                        },
                    ) { Text("📷 Photo of plate") }
                    OutlinedButton(
                        enabled = !working,
                        modifier = Modifier.weight(1f),
                        onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    ) { Text("🖼 From gallery") }
                }
                PhotoStatus(estimateState)
            }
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
        if (item.source == DataSource.AI_ESTIMATE) {
            Text("Your food · Claude estimate", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        val aliases = item.aliasList()
        if (aliases.isNotEmpty()) {
            Text(aliases.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuantitySheet(d: Draft, vm: AddFoodViewModel, onSaved: () -> Unit, onBack: () -> Unit) {
    var qtyText by remember(d.item.id) { mutableStateOf(formatQuantity(d.quantity)) }
    var pickingTime by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (d.editingEntryId != null) "Edit: ${d.item.name}" else d.item.name) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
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
                Text("${formatDay(d.consumedAt)}, ${formatTime(d.consumedAt)}", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { pickingDate = true }) { Text("Date") }
                TextButton(onClick = { pickingTime = true }) { Text("Time") }
            }
            if (pickingDate) {
                DateDialog(LocalDay.dateOf(d.consumedAt), onDismiss = { pickingDate = false }, onSet = { vm.setDate(it); pickingDate = false })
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

            if (d.editingEntryId != null && d.item.kind != app.intake.core.ItemKind.MEDICINE) {
                Text("How did you like it?", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Liking.entries.forEach { l ->
                        FilterChip(
                            selected = d.rating == l.score,
                            onClick = { vm.update { it.copy(rating = if (it.rating == l.score) null else l.score) } },
                            label = { Text("${l.emoji} ${l.label}") },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RATING_TAGS.forEach { tag ->
                        FilterChip(
                            selected = tag in d.tags,
                            onClick = { vm.update { it.copy(tags = if (tag in it.tags) it.tags - tag else it.tags + tag) } },
                            label = { Text(tag) },
                        )
                    }
                }
                Text("Ratings steer \"What should I eat?\" towards food you enjoy.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Text(if (d.editingEntryId != null) "Save changes" else "Log it")
            }
        }
    }

    if (pickingTime) {
        TimeDialog(d.consumedAt, onDismiss = { pickingTime = false }, onSet = { vm.setTime(it); pickingTime = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(atMillis: Long, onDismiss: () -> Unit, onSet: (LocalTime) -> Unit) {
    run {
        val current = Instant.ofEpochMilli(atMillis).atZone(LocalDay.DEFAULT_ZONE).toLocalTime()
        val state = rememberTimePickerState(initialHour = current.hour, initialMinute = current.minute)
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { onSet(LocalTime.of(state.hour, state.minute)) }) { Text("Set") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            text = { TimeInput(state = state) },
        )
    }
}

@Composable
private fun EstimateCard(query: String, state: EstimateState, onClick: () -> Unit) {
    val working = state is EstimateState.Working
    Card(
        Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp).clickable(enabled = !working, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (working) "Asking Claude…" else "Estimate \u201c$query\u201d with Claude",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    when (state) {
                        is EstimateState.Failed -> state.message
                        else -> "Name any food and amount. Only this text is sent to Claude."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is EstimateState.Failed) StatusColors.over else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (working) CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 2.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EstimateReviewScreen(r: EstimateReview, vm: AddFoodViewModel, onSaved: () -> Unit) {
    var pickingTime by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Check Claude's estimate") },
                navigationIcon = { TextButton(onClick = vm::cancelReview) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (r.method == app.intake.data.InputMethod.PHOTO) "${r.text}. Untick anything that isn't there and fix amounts with − and +."
                else "\u201c${r.text}\u201d",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.estimate.items.forEachIndexed { i, item ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = i in r.selected, onCheckedChange = { vm.toggleEstimateItem(i) })
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge)
                            val step = if (item.unit == PortionUnit.GRAM || item.unit == PortionUnit.ML) 25.0 else 0.5
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { vm.setEstimateQuantity(i, (item.quantity - step).coerceAtLeast(step)) },
                                    enabled = item.quantity > step,
                                ) { Text("−") }
                                Text(
                                    "${formatQuantity(item.quantity)} ${item.unitLabel} · ${item.grams.roundToInt()} ${if (item.kind == app.intake.core.ItemKind.DRINK) "ml" else "g"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                TextButton(onClick = { vm.setEstimateQuantity(i, item.quantity + step) }) { Text("+") }
                            }
                            val t = item.totals()
                            Text(
                                "Protein ${formatNutrient(t, Nutrient.PROTEIN)} g · Carbs ${formatNutrient(t, Nutrient.CARBS)} g · " +
                                    "Fat ${formatNutrient(t, Nutrient.FAT)} g · Sodium ${formatNutrient(t, Nutrient.SODIUM)} mg",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("${formatNutrient(item.totals(), Nutrient.ENERGY)} kcal", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (r.estimate.note.isNotBlank()) {
                Text(r.estimate.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("When", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${formatDay(r.consumedAt)}, ${formatTime(r.consumedAt)}", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { pickingDate = true }) { Text("Date") }
                TextButton(onClick = { pickingTime = true }) { Text("Time") }
            }
            if (pickingDate) {
                DateDialog(LocalDay.dateOf(r.consumedAt), onDismiss = { pickingDate = false }, onSet = { vm.setReviewDate(it); pickingDate = false })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealSlot.entries.forEach { s ->
                    FilterChip(selected = s == r.slot, onClick = { vm.setReviewSlot(s) }, label = { Text(s.label) })
                }
            }
            if (r.warnings.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = StatusColors.warn.copy(alpha = 0.15f))) {
                    Column(Modifier.padding(12.dp)) { r.warnings.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
            Text(
                "Total ${formatNutrient(r.totals, Nutrient.ENERGY)} kcal. These are estimates, marked as such in your log. " +
                    "Each item is saved as your own food so you can log it again from search.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { vm.saveReview(onSaved) }, enabled = r.selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(if (r.selected.size == 1) "Log 1 item" else "Log ${r.selected.size} items")
            }
        }
    }
    if (pickingTime) {
        TimeDialog(r.consumedAt, onDismiss = { pickingTime = false }, onSet = { vm.setReviewTime(it); pickingTime = false })
    }
}

@Composable
private fun PhotoStatus(state: EstimateState) {
    when (state) {
        is EstimateState.Working -> Row(
            Modifier.fillMaxWidth().padding(16.dp, 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text("Claude is looking at your plate…", style = MaterialTheme.typography.bodyMedium)
        }
        is EstimateState.Failed -> Text(
            state.message,
            style = MaterialTheme.typography.bodySmall,
            color = StatusColors.over,
            modifier = Modifier.padding(16.dp, 8.dp),
        )
        EstimateState.Idle -> Text(
            "Snap your plate and Claude estimates what's on it. Only the photo and your note are sent.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp, 6.dp),
        )
    }
}

@Composable
private fun PhotoNoteDialog(uri: Uri, onDismiss: () -> Unit, onEstimate: (String) -> Unit) {
    val context = LocalContext.current
    var note by rememberSaveable { mutableStateOf("") }
    var preview by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        preview = runCatching {
            withContext(Dispatchers.IO) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val scale = 640.0 / maxOf(info.size.width, info.size.height)
                    if (scale < 1.0) d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }.asImageBitmap()
            }
        }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Estimate this plate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                preview?.let {
                    Image(it, contentDescription = "Your plate", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(200.dp))
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("e.g. paneer, not tofu; ate half the rice") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { Button(onClick = { onEstimate(note) }) { Text("Estimate") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
