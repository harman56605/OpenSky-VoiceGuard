package com.opensky.android.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.opensky.android.agent.AgentEngine
import com.opensky.android.agent.AgentStepOutcome
import com.opensky.android.debug.CrashLogger
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.FloatingBarService
import com.opensky.android.service.OpenSkyAccessibilityService
import com.opensky.android.ui.theme.OpenSkyColors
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
    val overlayRunning by FloatingBarService.isRunning.collectAsState()
    var commandText by remember { mutableStateOf("") }
    var statusOutput by remember { mutableStateOf("Say what you need, or type below.") }
    var statusColor by remember { mutableStateOf(OpenSkyColors.Text2) }
    var isRecording by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var stopFlag by remember { mutableStateOf(false) }
    val waveLevels = remember { mutableStateListOf(0.15f, 0.25f, 0.2f, 0.3f, 0.2f, 0.15f, 0.25f, 0.18f) }

    var pendingPrompt by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<(() -> String)?>(null) }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    fun executeCommand(cmd: String) {
        if (cmd.isBlank()) return
        scope.launch {
            isWorking = true
            statusColor = OpenSkyColors.Ice
            statusOutput = "Working on \"$cmd\"..."
            try {
                when (val outcome = AgentEngine.runCommand(context, cmd, prefs) { stepMsg ->
                    statusOutput = stepMsg
                }) {
                    is AgentStepOutcome.Completed -> {
                        statusColor = OpenSkyColors.Ok
                        val tag = if (outcome.usedAi) "Opensky" else "Local (0 tokens)"
                        statusOutput = "$tag · ${outcome.message}"
                    }
                    is AgentStepOutcome.Blocked -> {
                        statusColor = OpenSkyColors.Stop
                        statusOutput = outcome.reason
                    }
                    is AgentStepOutcome.NeedsConfirmation -> {
                        statusColor = OpenSkyColors.Warn
                        pendingPrompt = outcome.prompt
                        pendingAction = outcome.execute
                    }
                }
            } catch (t: Throwable) {
                statusColor = OpenSkyColors.Warn
                statusOutput = "Could not finish: ${t.message ?: "Unexpected error"}"
            } finally {
                isWorking = false
            }
        }
    }

    val fallbackSpeechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                commandText = spoken
                executeCommand(spoken)
            } else {
                statusColor = OpenSkyColors.Warn
                statusOutput = "Didn't catch that. Type your command instead."
            }
        } else {
            statusColor = OpenSkyColors.Text2
            statusOutput = "Listening cancelled. You can type instead."
        }
    }

    fun launchSystemSpeechDialog() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Opensky…")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            fallbackSpeechLauncher.launch(intent)
        } catch (_: Throwable) {
            statusColor = OpenSkyColors.Warn
            statusOutput = "Voice typing isn't available on this phone. Type your command above."
        }
    }

    fun startSpeechToTextAfterVerify() {
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                launchSystemSpeechDialog()
                return
            }
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    statusColor = OpenSkyColors.Ice
                    statusOutput = "Voice verified · Speak your command now..."
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    try { sr.destroy() } catch (_: Throwable) {}
                    // Fallback to system speech dialog on Vivo/MIUI error 7/9/11
                    launchSystemSpeechDialog()
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull().orEmpty()
                    try { sr.destroy() } catch (_: Throwable) {}
                    if (spoken.isNotBlank()) {
                        commandText = spoken
                        executeCommand(spoken)
                    } else {
                        statusColor = OpenSkyColors.Warn
                        statusOutput = "No command heard. Try again or type above."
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
        } catch (_: Throwable) {
            launchSystemSpeechDialog()
        }
    }

    fun startVoiceFlow() {
        if (isRecording) {
            stopFlag = true
            return
        }
        if (prefs.requireVoiceVerification) {
            if (!prefs.hasVoiceprint()) {
                statusColor = OpenSkyColors.Warn
                statusOutput = "Enroll your voiceprint in the Voice ID tab first."
                return
            }
            stopFlag = false
            isRecording = true
            statusColor = OpenSkyColors.Ice
            statusOutput = "Checking your voice… speak for 2 seconds, then tap Stop."
            scope.launch {
                try {
                    val recResult = recorder.recordUntilStopped(
                        maxDurationMs = 3500L,
                        onAmplitude = { amp ->
                            waveLevels.removeAt(0)
                            waveLevels.add(amp.coerceIn(0.1f, 1f))
                        },
                        shouldStop = { stopFlag }
                    )
                    isRecording = false
                    if (recResult.error != null) {
                        statusColor = OpenSkyColors.Warn
                        statusOutput = recResult.error
                        return@launch
                    }
                    val res = SpeakerVerifier.verify(
                        recResult.pcm,
                        prefs.getVoiceprint(),
                        prefs.voiceThreshold
                    )
                    if (res.verified) {
                        prefs.appendAuditLog("VOICE_OK: ${res.reason}")
                        startSpeechToTextAfterVerify()
                    } else {
                        prefs.appendAuditLog("VOICE_REJECTED: ${res.reason}")
                        statusColor = OpenSkyColors.Stop
                        statusOutput = "Access denied · ${res.reason}"
                    }
                } catch (t: Throwable) {
                    isRecording = false
                    statusColor = OpenSkyColors.Warn
                    statusOutput = "Microphone error: ${t.message ?: "Try typing instead."}"
                }
            }
        } else {
            startSpeechToTextAfterVerify()
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        if (granted) {
            statusColor = OpenSkyColors.Ok
            statusOutput = "Microphone is on. Tap the mic button to speak."
        } else {
            statusColor = OpenSkyColors.Warn
            statusOutput = "Microphone is off. You can still type commands above."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenSkyColors.NightSkyBrush)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Opensky Command Bar (#bar from bar.html)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(OpenSkyColors.SurfaceSolid)
                .border(1.dp, OpenSkyColors.Line, RoundedCornerShape(22.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Brand orb
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(OpenSkyColors.BrandGlowBrush)
                )

                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(OpenSkyColors.Stop)
                    )
                    VoiceWaveCanvas(
                        levels = waveLevels,
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                    )
                } else {
                    BasicTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        singleLine = true,
                        textStyle = TextStyle(color = OpenSkyColors.Text, fontSize = 15.sp),
                        cursorBrush = SolidColor(OpenSkyColors.Ice),
                        decorationBox = { inner ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OpenSkyColors.Well)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                if (commandText.isEmpty()) {
                                    Text(
                                        "Ask Opensky…",
                                        color = OpenSkyColors.Text3,
                                        fontSize = 15.sp
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (commandText.isNotBlank() && !isRecording) {
                    IconButton(
                        onClick = { executeCommand(commandText) },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(OpenSkyColors.Primary)
                    ) {
                        Icon(
                            Icons.Default.ArrowUpward,
                            contentDescription = "Run",
                            tint = OpenSkyColors.OnLight,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        if (!hasAudioPerm) {
                            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            startVoiceFlow()
                        }
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (isRecording) OpenSkyColors.Primary else OpenSkyColors.Accent
                        )
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isRecording) "Stop" else "Start listening",
                        tint = if (isRecording) OpenSkyColors.OnLight else OpenSkyColors.Text,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(OpenSkyColors.Line)
            )
            Spacer(Modifier.height(10.dp))

            // Sheet reply area
            Text(
                text = statusOutput,
                color = statusColor,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        // Floating Skydive/Opensky Bar Over Other Apps
        Surface(
            color = OpenSkyColors.Fill,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, OpenSkyColors.Line, RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    if (overlayRunning) "Floating bar is active" else "Floating bar over apps",
                    color = if (overlayRunning) OpenSkyColors.Ok else OpenSkyColors.Ice,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Keep a draggable Opensky pill bar on top of every app, like Skydive on desktop.",
                    color = OpenSkyColors.Text2,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        try {
                            if (overlayRunning) {
                                context.stopService(Intent(context, FloatingBarService::class.java))
                            } else if (!Settings.canDrawOverlays(context)) {
                                CrashLogger.log("OVERLAY", "Requesting SYSTEM_ALERT_WINDOW permission")
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            } else {
                                context.startService(Intent(context, FloatingBarService::class.java))
                            }
                        } catch (t: Throwable) {
                            CrashLogger.log("OVERLAY_ERR", "${t.javaClass.simpleName}: ${t.message}")
                            statusColor = OpenSkyColors.Warn
                            statusOutput = "Floating bar error: ${t.message}"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (overlayRunning) OpenSkyColors.Stop else OpenSkyColors.Primary,
                        contentColor = OpenSkyColors.OnLight
                    )
                ) {
                    Text(
                        if (overlayRunning) "Stop floating bar" else "Turn on floating bar",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Control & Protection Status Card
        Surface(
            color = OpenSkyColors.Fill,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, OpenSkyColors.Line, RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    if (accConnected) "Click & type control is on" else "Turn on phone control",
                    color = if (accConnected) OpenSkyColors.Ok else OpenSkyColors.Warn,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Voiceprint: ${if (prefs.hasVoiceprint()) "Active" else "Not set"} · Payment lock: ${if (prefs.strictPaymentLock) "On" else "Off"}",
                    color = OpenSkyColors.Text2,
                    fontSize = 13.sp
                )
                if (!accConnected) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            } catch (_: Throwable) {}
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OpenSkyColors.Primary,
                            contentColor = OpenSkyColors.OnLight
                        )
                    ) {
                        Text("Turn on control", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Quick zero-token commands
        Text(
            "Instant local commands (0 tokens)",
            color = OpenSkyColors.Text2,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Screenshot lo", "Torch on", "Torch off", "Battery", "Home").forEach { quick ->
                AssistChip(
                    onClick = {
                        commandText = quick
                        executeCommand(quick)
                    },
                    label = { Text(quick, color = OpenSkyColors.Text, fontSize = 13.sp) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = OpenSkyColors.Fill
                    ),
                    border = AssistChipDefaults.assistChipBorder(
                        enabled = true,
                        borderColor = OpenSkyColors.Line
                    )
                )
            }
        }
    }

    if (pendingPrompt != null && pendingAction != null) {
        AlertDialog(
            containerColor = OpenSkyColors.SurfaceSolid,
            onDismissRequest = {
                pendingPrompt = null
                pendingAction = null
                statusColor = OpenSkyColors.Text2
                statusOutput = "Not run. Nothing changed."
            },
            title = { Text("Allow this action?", color = OpenSkyColors.Text) },
            text = { Text(pendingPrompt ?: "", color = OpenSkyColors.Text2) },
            confirmButton = {
                Button(
                    onClick = {
                        val action = pendingAction
                        pendingPrompt = null
                        pendingAction = null
                        if (prefs.biometricForRiskyActions && activity != null && canUseBiometric(activity)) {
                            showBiometricPrompt(
                                activity,
                                onSuccess = {
                                    statusColor = OpenSkyColors.Ok
                                    statusOutput = action?.invoke() ?: "Done."
                                },
                                onFail = {
                                    statusColor = OpenSkyColors.Stop
                                    statusOutput = "Verification failed. Action blocked."
                                }
                            )
                        } else {
                            statusColor = OpenSkyColors.Ok
                            statusOutput = action?.invoke() ?: "Done."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OpenSkyColors.Primary,
                        contentColor = OpenSkyColors.OnLight
                    )
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPrompt = null
                    pendingAction = null
                    statusColor = OpenSkyColors.Text2
                    statusOutput = "Not run. Nothing changed."
                }) {
                    Text("Don't allow", color = OpenSkyColors.Text2)
                }
            }
        )
    }
}

@Composable
private fun VoiceWaveCanvas(levels: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val count = levels.size.coerceAtLeast(1)
        val barWidth = (size.width / (count * 1.8f)).coerceAtLeast(4f)
        val gap = (size.width - barWidth * count) / (count + 1)
        for (i in levels.indices) {
            val h = (size.height * levels[i]).coerceIn(6f, size.height)
            val x = gap + i * (barWidth + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = OpenSkyColors.Ice,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun canUseBiometric(activity: FragmentActivity): Boolean {
    return try {
        val bm = BiometricManager.from(activity)
        bm.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (_: Throwable) {
        false
    }
}

private fun showBiometricPrompt(
    activity: FragmentActivity,
    onSuccess: () -> Unit,
    onFail: () -> Unit
) {
    try {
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
            .setTitle("Confirm sensitive action")
            .setSubtitle("Verify your identity to proceed")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    } catch (_: Throwable) {
        onFail()
    }
}
