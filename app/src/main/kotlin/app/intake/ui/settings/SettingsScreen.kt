package app.intake.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.intake.IntakeApplication
import app.intake.core.ClaudeMealEstimator
import app.intake.ui.theme.StatusColors

@Composable
fun SettingsScreen() {
    val keys = (LocalContext.current.applicationContext as IntakeApplication).apiKeys
    var hasKey by remember { mutableStateOf(keys.hasKey) }
    var keyText by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(keys.baseUrl ?: "") }
    var saved by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Claude meal estimates", style = MaterialTheme.typography.titleLarge)
        Text(
            "Typed meals are sent to Claude (${ClaudeMealEstimator.MODEL}) to estimate calories and nutrients. " +
                "Only the text you type is sent, never your history, profile or health data. " +
                "Create an API key in the Claude Console (platform.claude.com) under API keys. Usage is billed to that account.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            if (hasKey) "API key saved (encrypted on this phone)." else "No API key yet.",
            color = if (hasKey) StatusColors.ok else StatusColors.warn,
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = keyText,
            onValueChange = { keyText = it; saved = false },
            label = { Text(if (hasKey) "Replace API key" else "API key (sk-ant-…)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; saved = false },
            label = { Text("Proxy URL (optional, leave empty)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (keyText.isNotBlank()) keys.apiKey = keyText
                keys.baseUrl = baseUrl
                keyText = ""
                hasKey = keys.hasKey
                saved = true
            }) { Text("Save") }
            if (hasKey) {
                OutlinedButton(onClick = {
                    keys.apiKey = null
                    hasKey = false
                    saved = false
                }) { Text("Remove key") }
            }
        }
        if (saved) Text("Saved.", color = StatusColors.ok)

        val context = LocalContext.current
        val version = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        }
        Text("App version $version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
