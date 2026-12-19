package com.opensky.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.opensky.android.security.SecurePrefs
import com.opensky.android.ui.theme.OpenSkyColors
import com.opensky.android.voice.AudioRecorder
import com.opensky.android.voice.SpeakerVerifier
import kotlinx.coroutines.launch

@Composable
fun VoiceEnrollScreen(prefs: SecurePrefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { AudioRecorder() }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var statusText by remember {
        mutableStateOf(
            if (prefs.hasVoiceprint()) "Owner voiceprint is active."
            else "Record 3 short voice samples (2-3 sec each) to lock Opensky to your voice."
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted
        statusText = if (granted) {
            "Microphone is on. Tap Record Sample (1/3) to begin."
        } else {
            "Microphone permission was denied. Turn it on in Phone Settings to enroll."
        }
    }

    val samples = remember { mutableStateListOf<FloatArray>() }
    var isRecording by remember { mutableStateOf(false) }
    var stopFlag by remember { mutableStateOf(false) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var enrolled by remember { mutableStateOf(prefs.hasVoiceprint()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenSkyColors.NightSkyBrush)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Let Opensky hear only you",
            color = OpenSkyColors.Text,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold
        )

        Surface(
            color = OpenSkyColors.Fill,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, OpenSkyColors.Line, RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    if (enrolled) "Voiceprint active" else "Not enrolled yet",
                    fontWeight = FontWeight.SemiBold,
                    color = if (enrolled) OpenSkyColors.Ok else OpenSkyColors.Warn
                )
                Spacer(Modifier.height(6.dp))
                Text(statusText, color = OpenSkyColors.Text2, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (isRecording) amplitude else samples.size / 3f },
                    color = if (isRecording) OpenSkyColors.Ice else OpenSkyColors.Ok,
                    trackColor = OpenSkyColors.Well,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Samples collected: ${samples.size} / 3",
                    color = OpenSkyColors.Text3,
                    fontSize = 13.sp
                )
            }
        }

        if (!hasAudioPerm) {
            Button(
                onClick = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = OpenSkyColors.Primary,
                    contentColor = OpenSkyColors.OnLight
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Turn on microphone", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (isRecording) {
                            stopFlag = true
                        } else {
                            stopFlag = false
                            isRecording = true
                            statusText = "Speak clearly for 2-3 seconds, then tap Stop..."
                            scope.launch {
                                try {
                                    val recResult = recorder.recordUntilStopped(
                                        maxDurationMs = 4500L,
                                        onAmplitude = { amplitude = it },
                                        shouldStop = { stopFlag }
                                    )
                                    isRecording = false
                                    amplitude = 0f
                                    if (recResult.error != null) {
                                        statusText = recResult.error
                                        return@launch
                                    }
                                    val vec = SpeakerVerifier.extractVoiceprint(recResult.pcm)
                                    if (vec == null) {
                                        statusText = "Too short or quiet. Speak a full sentence and try again."
                                    } else {
                                        samples.add(vec)
                                        if (samples.size >= 3) {
                                            val avg = SpeakerVerifier.averageVoiceprints(samples)
                                            if (avg != null) {
                                                prefs.saveVoiceprint(avg)
                                                prefs.appendAuditLog("VOICEPRINT: Enrolled new owner voiceprint")
                                                enrolled = true
                                                samples.clear()
                                                statusText = "Saved! Only your voice can operate Opensky."
                                            }
                                        } else {
                                            statusText = "Sample ${samples.size}/3 saved. Record ${3 - samples.size} more."
                                        }
                                    }
                                } catch (t: Throwable) {
                                    isRecording = false
                                    amplitude = 0f
                                    statusText = "Recording failed: ${t.message ?: "Unknown error"}"
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OpenSkyColors.Primary,
                        contentColor = OpenSkyColors.OnLight
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isRecording) "Stop" else "Record (${samples.size + 1}/3)")
                }

                if (enrolled && !isRecording) {
                    OutlinedButton(
                        onClick = {
                            stopFlag = false
                            isRecording = true
                            statusText = "Say anything for 2-3 seconds to test match..."
                            scope.launch {
                                try {
                                    val recResult = recorder.recordUntilStopped(
                                        maxDurationMs = 3500L,
                                        onAmplitude = { amplitude = it },
                                        shouldStop = { stopFlag }
                                    )
                                    isRecording = false
                                    amplitude = 0f
                                    if (recResult.error != null) {
                                        statusText = recResult.error
                                        return@launch
                                    }
                                    val res = SpeakerVerifier.verify(
                                        recResult.pcm,
                                        prefs.getVoiceprint(),
                                        prefs.voiceThreshold
                                    )
                                    statusText = if (res.verified) {
                                        "Matched: ${res.reason}"
                                    } else {
                                        "Rejected: ${res.reason}"
                                    }
                                } catch (t: Throwable) {
                                    isRecording = false
                                    amplitude = 0f
                                    statusText = "Test failed: ${t.message ?: "Unknown error"}"
                                }
                            }
                        }
                    ) {
                        Text("Test Voice", color = OpenSkyColors.Text)
                    }
                }
            }

            if (enrolled && !isRecording) {
                OutlinedButton(
                    onClick = {
                        prefs.clearVoiceprint()
                        samples.clear()
                        enrolled = false
                        statusText = "Voiceprint cleared. Record 3 samples to re-enroll."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Reset voiceprint", color = OpenSkyColors.Stop)
                }
            }
        }
    }
}
