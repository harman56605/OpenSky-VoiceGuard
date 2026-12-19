package com.opensky.android.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opensky.android.security.SecurePrefs

@Composable
fun SecuritySettingsScreen(prefs: SecurePrefs) {
    val context = LocalContext.current
    var requireVoice by remember { mutableStateOf(prefs.requireVoiceVerification) }
    var voiceThreshold by remember { mutableFloatStateOf(prefs.voiceThreshold) }
    var strictPayment by remember { mutableStateOf(prefs.strictPaymentLock) }
    var biometricRisky by remember { mutableStateOf(prefs.biometricForRiskyActions) }
    var redactSensitive by remember { mutableStateOf(prefs.redactSensitiveText) }
    var protectedPkgs by remember { mutableStateOf(prefs.protectedPackages) }
    var auditLogs by remember { mutableStateOf(prefs.getAuditLogs()) }
    var showAppPicker by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Security & Privacy Vault",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Anti-keylogger active: keystrokes and password fields are never captured or sent to AI.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        item {
            SecurityToggleCard(
                title = "Strict Payment & Banking Lock",
                subtitle = "Completely pause AI & screen reading inside GPay, PhonePe, Paytm, and banking apps.",
                checked = strictPayment,
                onCheckedChange = {
                    strictPayment = it
                    prefs.strictPaymentLock = it
                }
            )
        }

        item {
            SecurityToggleCard(
                title = "Biometric / PIN for Risky Actions",
                subtitle = "Ask fingerprint/PIN before opening protected apps or running high-risk actions.",
                checked = biometricRisky,
                onCheckedChange = {
                    biometricRisky = it
                    prefs.biometricForRiskyActions = it
                }
            )
        }

        item {
            SecurityToggleCard(
                title = "Owner Voiceprint Lock",
                subtitle = "Block all voice commands unless your enrolled voiceprint matches.",
                checked = requireVoice,
                onCheckedChange = {
                    requireVoice = it
                    prefs.requireVoiceVerification = it
                }
            )
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Voice Match Strictness: ${(voiceThreshold * 100).toInt()}%",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Higher = stricter against other voices. Lower = easier in noisy rooms.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = voiceThreshold,
                        onValueChange = {
                            voiceThreshold = it
                            prefs.voiceThreshold = it
                        },
                        valueRange = 0.60f..0.92f
                    )
                }
            }
        }

        item {
            SecurityToggleCard(
                title = "Redact OTPs & Card Numbers",
                subtitle = "Strip OTP codes and card numbers before any AI API call.",
                checked = redactSensitive,
                onCheckedChange = {
                    redactSensitive = it
                    prefs.redactSensitiveText = it
                }
            )
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Protected Payment & Sensitive Apps (${protectedPkgs.size})",
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { showAppPicker = true }) {
                        Text("Manage Protected Apps")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Local Security Audit Log", fontWeight = FontWeight.SemiBold)
                TextButton(onClick = {
                    prefs.clearAuditLogs()
                    auditLogs = emptyList()
                }) {
                    Text("Clear")
                }
            }
        }

        if (auditLogs.isEmpty()) {
            item {
                Text(
                    "No security events logged yet.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else {
            items(auditLogs) { log ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = log,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }

    if (showAppPicker) {
        val pm = context.packageManager
        val installedApps = remember {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                .distinctBy { it.second }
                .sortedBy { it.first.lowercase() }
        }
        var search by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            title = { Text("Protected Apps") },
            text = {
                Column(modifier = Modifier.height(360.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Search app") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn {
                        val filtered = installedApps.filter {
                            search.isBlank() ||
                                it.first.contains(search, true) ||
                                it.second.contains(search, true)
                        }
                        items(filtered) { (label, pkg) ->
                            val isChecked = protectedPkgs.contains(pkg)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        val updated = protectedPkgs.toMutableSet()
                                        if (checked) updated.add(pkg) else updated.remove(pkg)
                                        protectedPkgs = updated
                                        prefs.protectedPackages = updated
                                    }
                                )
                                Column {
                                    Text(label, style = MaterialTheme.typography.bodyMedium)
                                    Text(pkg, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(onClick = { showAppPicker = false }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
private fun SecurityToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
