package app.intake.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.intake.IntakeApplication
import app.intake.ui.log.AddFoodScreen
import app.intake.ui.body.BodyScreen
import app.intake.ui.meds.MedicinesScreen
import app.intake.ui.settings.SettingsScreen
import app.intake.ui.theme.IntakeTheme
import app.intake.ui.today.TodayScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as IntakeApplication
        setContent {
            IntakeTheme {
                val seeded by app.seeded.collectAsStateWithLifecycle()
                if (seeded) IntakeAppUi() else Loading()
            }
        }
    }
}

private enum class Tab(val label: String, val glyph: String) {
    TODAY("Today", "🍽"),
    MEDICINES("Medicines", "💊"),
    BODY("Body", "⚖"),
    SETTINGS("Settings", "⚙"),
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/**
 * Bottom bar on the Fold7 cover screen; navigation rail and two-pane Today when unfolded
 * (600 dp or wider).
 */
@Composable
private fun IntakeAppUi() {
    // Medicine reminders need notification permission (Android 13+); ask once on first open.
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Health Connect only serves apps in the foreground, so sync body data on open.
        val app = context.applicationContext as IntakeApplication
        runCatching {
            if (app.healthSync.isAvailable && app.healthSync.grantedPermissions().isNotEmpty()) app.healthSync.sync()
        }
    }

    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    var addingFood by rememberSaveable { mutableStateOf(false) }
    var editingEntryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var loggingItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The day shown on Today when logging was opened, as ISO text so it survives recreation.
    var logDate by rememberSaveable { mutableStateOf<String?>(null) }
    val forDate = logDate?.let { java.time.LocalDate.parse(it) }

    loggingItemId?.let { id ->
        AddFoodScreen(onDone = { loggingItemId = null }, preselectItemId = id, forDate = forDate)
        return
    }

    editingEntryId?.let { id ->
        AddFoodScreen(onDone = { editingEntryId = null }, editEntryId = id)
        return
    }
    if (addingFood) {
        BackHandler { addingFood = false }
        AddFoodScreen(onDone = { addingFood = false }, forDate = forDate)
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
            bottomBar = {
                if (!wide) NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Text(t.glyph) },
                            label = { Text(t.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Row(Modifier.padding(padding).fillMaxSize()) {
                if (wide) NavigationRail {
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Text(t.glyph) },
                            label = { Text(t.label) },
                        )
                    }
                }
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        Tab.TODAY -> TodayScreen(
                            twoPane = wide,
                            onAddFood = { logDate = it.toString(); addingFood = true },
                            onEditEntry = { editingEntryId = it },
                            onLogItem = { id, date -> logDate = date.toString(); loggingItemId = id },
                        )
                        Tab.MEDICINES -> MedicinesScreen()
                        Tab.BODY -> BodyScreen()
                        Tab.SETTINGS -> SettingsScreen()
                    }
                }
            }
        }
    }
}
