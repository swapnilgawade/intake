package app.intake.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(primary = Color(0xFF2E6B4F), secondary = Color(0xFF8A5A00))
private val Dark = darkColorScheme(primary = Color(0xFF8FD5B0), secondary = Color(0xFFF2BE5C))

@Composable
fun IntakeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Colours for under / on track / over, used by limit nutrients such as sodium. */
object StatusColors {
    val ok = Color(0xFF2E7D32)
    val warn = Color(0xFFE08A00)
    val over = Color(0xFFC62828)
}
