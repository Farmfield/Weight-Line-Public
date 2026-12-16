package se.farmfield.weightline.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import se.farmfield.weightline.ui.ReportUiState
import se.farmfield.weightline.ui.components.SectionCard
import java.util.Locale

@Composable
fun ZeppConnectionCard(state: ReportUiState, connect: (String, String, String) -> Unit, disconnect: () -> Unit) {
    // Deliberately not saveable: credentials disappear when leaving this screen.
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("SE") }
    SectionCard(title = "Zepp Cloud", subtitle = if (state.zeppConnected) "Connected on this device" else "Optional cardio evidence for health and weight reports") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Fetches workout heart rate, speed, elevation and nightly sleep for your selected report period and the preceding comparison period, only when you generate a report. Zepp sleep replaces an incomplete Health Connect sleep segment for the same night.",
                style = MaterialTheme.typography.bodySmall)
            if (state.zeppConnected) {
                OutlinedButton(onClick = disconnect, enabled = !state.busy) { Text("Disconnect Zepp") }
            } else {
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Zepp email") },
                    singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Zepp password") },
                    singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(value = country, onValueChange = { country = it.uppercase(Locale.ROOT).filter(Char::isLetter).take(2) },
                    label = { Text("Account country code") }, singleLine = true, enabled = !state.busy)
                Button(onClick = { connect(email.trim(), password, country); password = "" },
                    enabled = !state.busy && email.isNotBlank() && password.isNotEmpty() && country.matches(Regex("[A-Z]{2}"))) {
                    Text("Connect Zepp")
                }
            }
            Text("Your password is used only to sign in. The session token is encrypted on this device. Reports contain processed sensor evidence, without GPS coordinates or credentials. Zepp's unofficial cloud interface may change or require reconnection.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
