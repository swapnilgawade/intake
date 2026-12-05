package app.intake.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.intake.ui.theme.IntakeTheme

/** Shown by Health Connect when the user asks why the app wants health data. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            IntakeTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("How Intake uses your health data", style = MaterialTheme.typography.titleLarge)
                        Text("Intake reads weight, body fat, BMR, height, blood pressure, steps and exercise calories from Health Connect to set your daily calorie and nutrient targets and to show trends next to what you eat.")
                        Text("This data is stored only on this phone, in the app's private storage. It is never uploaded, shared or sent to any AI service.")
                        Text("You can remove access at any time in Health Connect settings, and delete the app's data from Android settings.")
                    }
                }
            }
        }
    }
}
