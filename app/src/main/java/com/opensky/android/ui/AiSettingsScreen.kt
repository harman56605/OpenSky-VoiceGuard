package com.opensky.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.opensky.android.security.AiProvider
import com.opensky.android.security.SecurePrefs

@Composable
fun AiSettingsScreen(prefs: SecurePrefs) {
    var localRouter by remember { mutableStateOf(prefs.localRouterEnabled) }
    var selectedProvider by remember { mutableStateOf(prefs.aiProvider) }
    var apiKey by remember { mutableStateOf(prefs.apiKey) }
    var modelName by remember { mutableStateOf(prefs.modelName) }
    var showKey by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "AI & Token-Saver Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Local Script Router (0 Tokens)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Run screenshot, torch, volume, battery, scroll & app-open locally without calling AI API.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = localRouter,
                    onCheckedChange = {
                        localRouter = it
                        prefs.localRouterEnabled = it
                    }
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Select AI Provider", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                AiProvider.entries.forEach { provider ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedProvider == provider,
                            onClick = {
                                selectedProvider = provider
                                prefs.aiProvider = provider
                            }
                        )
                        Column {
                            Text(provider.displayName)
                            Text(
                                "Default: ${provider.defaultModel}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                savedBanner = false
            },
            label = { Text("API Key (Encrypted in Android Keystore)") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showKey = !showKey }) {
                    Text(if (showKey) "Hide" else "Show")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = modelName,
            onValueChange = {
                modelName = it
                savedBanner = false
            },
            label = { Text("Custom Model (optional, leave blank for default)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                prefs.aiProvider = selectedProvider
                prefs.apiKey = apiKey
                prefs.modelName = modelName
                savedBanner = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Encrypted Settings")
        }

        if (savedBanner) {
            Text(
                "Saved securely with AES-256 EncryptedSharedPreferences.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
