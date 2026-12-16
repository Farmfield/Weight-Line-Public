package se.farmfield.weightline.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import se.farmfield.weightline.ui.theme.WeightlineTheme

class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WeightlineTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RationaleContent(onClose = { finish() })
                }
            }
        }
    }
}

@Composable
private fun RationaleContent(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = "Health data in Weight Line Public",
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Weight Line Public reads nutrition, weight, body composition and activity data from Health Connect to show your energy balance, weight trend and local forecast. It never writes Health Connect records. These pages and their history stay on this device. On the optional Report page you can choose the local Health Bridge Public .xlsx workbook read-only; it is never modified. If you connect ChatGPT and generate a report, the prepared health snapshot and your local notes are sent for analysis. Connecting Zepp optionally adds workout sensor evidence and nightly sleep fetched for that report; GPS coordinates and credentials are excluded. There is no background cloud collection and no Google Drive, Sheets or Google Cloud service is used. You can revoke Health Connect access at any time in its settings, forget the chosen health file, and disconnect report services in Weight Line Public Settings.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        Button(onClick = onClose) {
            Text("Close")
        }
    }
}
