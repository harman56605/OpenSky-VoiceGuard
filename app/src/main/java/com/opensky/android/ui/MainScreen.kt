package com.opensky.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.opensky.android.agent.AgentEngine
import com.opensky.android.agent.AgentStepOutcome
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.OpenSkyAccessibilityService
import com.opensky.android.voice.AudioRecorder
import com.opensky.android.voice.SpeakerVerifier
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(prefs: SecurePrefs) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val recorder = remember { AudioRecorder() }

    val accConnected by OpenSkyAccessibilityService.isConnected.collectAsState()
    var commandText by remember { mutableStateOf("") }
    var statusOutput by remember { mutableStateOf("Ready. Tap Speak or enter a command.") }
    var isRecording by remember { mutableStateOf(false) }
    var stopFlag by remember { mutableStateOf(false) }
    var amplitude by remember { mutableFloatStateOf(0f) }

    var pendingPrompt by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<(() -> String)?>(null) }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasAudioPerm = granted }

    fun executeCommand(cmd: String) {
        if (cmd.isBlank()) return
        scope.launch {
            statusOutput = "Processing: \"$cmd\"..."
            when (val outcome = AgentEngine.runCommand(context, cmd, prefs)) {
                is AgentStepOutcome.Completed -> {
                    val tag = if (outcome.usedAi) "[AI]" else "[LOCAL 0-TOKEN]"
                    statusOutput = "$tag ${outcome.message}"
                }
                is AgentStepOutcome.Blocked -> {
                    statusOutput = "BLOCKED: ${outcome.reason}"
                }
                is AgentStepOutcome.NeedsConfirmation -> {
                    pendingPrompt = outcome.prompt
                    pendingAction = outcome.execute
                }
            }
        }
    }

    fun startSpeechToTextAfterVerify() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            statusOutput = "Voice verified! SpeechRecognizer unavailable — type command below."
            return
        }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                statusOutput = "Owner verified! Speak your command now..."
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                statusOutput = "Speech recognition error ($error). You can type the command."
                sr.destroy()
            }
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = matches?.firstOrNull().orEmpty()
                sr.destroy()
                if (spoken.isNotBlank()) {
                    commandText = spoken
                    executeCommand(spoken)
                } else {
                    statusOutput = "No command heard."
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        sr.startListening(intent)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "OpenSky VoiceGuard",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (accConnected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.errorContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    if (accConnected) "Accessibility Control: ACTIVE" else "Accessibility Control: OFF",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Voiceprint: ${if (prefs.hasVoiceprint()) "Enrolled" else "Not Enrolled"} | Payment Lock: ${if (prefs.strictPaymentLock) "ON" else "OFF"}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!accConnected) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }) {
                        Text("Enable Accessibility Service")
                    }
                }
            }
        }

        Button(
            onClick = {
                if (!hasAudioPerm) {
                    permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@Button
                }
                if (isRecording) {
                    stopFlag = true
                    return@Button
                }
                if (prefs.requireVoiceVerification) {
                    if (!prefs.hasVoiceprint()) {
                        statusOutput = "Enroll your voiceprint in the Voice ID tab first!"
                        return@Button
                    }
                    stopFlag = false
                    isRecording = true
                    statusOutput = "Verifying your voice (speak 2 sec, then tap Stop)..."
                    scope.launch {
                        val pcm = recorder.recordUntilStopped(
                            maxDurationMs = 3500L,
                            onAmplitude = { amplitude = it },
                            shouldStop = { stopFlag }
                        )
                        isRecording = false
                        amplitude = 0f
                        val res = SpeakerVerifier.verify(pcm, prefs.getVoiceprint(), prefs.voiceThreshold)
                        if (res.verified) {
                            prefs.appendAuditLog("VOICE_OK: ${res.reason}")
                            startSpeechToTextAfterVerify()
                        } else {
                            prefs.appendAuditLog("VOICE_REJECTED: ${res.reason}")
                            statusOutput = "ACCESS DENIED: ${res.reason}"
                        }
                    }
                } else {
                    startSpeechToTextAfterVerify()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isRecording) "Stop Voice Check" else "Speak (Voice-Verified)")
        }

        if (isRecording) {
            LinearProgressIndicator(progress = { amplitude }, modifier = Modifier.fillMaxWidth())
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Or type command") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { executeCommand(commandText) },
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text("Run")
            }
        }

        Text("Zero-Token Quick Commands:", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Screenshot lo", "Torch on", "Torch off", "Battery", "Home").forEach { quick ->
                AssistChip(
                    onClick = {
                        commandText = quick
                        executeCommand(quick)
                    },
                    label = { Text(quick) }
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("Status", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(statusOutput, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    if (pendingPrompt != null && pendingAction != null) {
        AlertDialog(
            onDismissRequest = {
                pendingPrompt = null
                pendingAction = null
                statusOutput = "Action cancelled by user."
            },
            title = { Text("Security Permission Required") },
            text = { Text(pendingPrompt ?: "") },
            confirmButton = {
                Button(onClick = {
                    val action = pendingAction
                    pendingPrompt = null
                    pendingAction = null
                    if (prefs.biometricForRiskyActions && activity != null && canUseBiometric(activity)) {
                        showBiometricPrompt(activity, onSuccess = {
                            statusOutput = action?.invoke() ?: "Executed."
                        }, onFail = {
                            statusOutput = "Biometric verification failed. Action blocked."
                        })
                    } else {
                        statusOutput = action?.invoke() ?: "Executed."
                    }
                }) {
                    Text("Approve")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPrompt = null
                    pendingAction = null
                    statusOutput = "Action denied by user."
                }) {
                    Text("Deny")
                }
            }
        )
    }
}

private fun canUseBiometric(activity: FragmentActivity): Boolean {
    val bm = BiometricManager.from(activity)
    return bm.canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    ) == BiometricManager.BIOMETRIC_SUCCESS
}

private fun showBiometricPrompt(
    activity: FragmentActivity,
    onSuccess: () -> Unit,
    onFail: () -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onFail()
            }
            override fun onAuthenticationFailed() {
                onFail()
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Confirm Sensitive Action")
        .setSubtitle("Verify your identity to proceed")
        .setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        .build()
    prompt.authenticate(info)
}
