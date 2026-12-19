package com.opensky.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.core.content.ContextCompat
import com.opensky.android.security.SecurePrefs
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
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasAudioPerm = granted }

    val samples = remember { mutableStateListOf<FloatArray>() }
    var isRecording by remember { mutableStateOf(false) }
    var stopFlag by remember { mutableStateOf(false) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var statusText by remember {
        mutableStateOf(
            if (prefs.hasVoiceprint()) "Owner voiceprint is enrolled and active."
            else "Record 3 short voice samples (2-3 sec each) to lock the app to your voice."
        )
    }
    var enrolled by remember { mutableStateOf(prefs.hasVoiceprint()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Owner Voiceprint Setup",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    if (enrolled) "Status: Voiceprint Active" else "Status: Not Enrolled",
                    fontWeight = FontWeight.SemiBold,
                    color = if (enrolled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(6.dp))
                Text(statusText, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (isRecording) amplitude else samples.size / 3f },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Samples collected: ${samples.size} / 3",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (!hasAudioPerm) {
            Button(
                onClick = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Grant Microphone Permission")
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
                                val pcm = recorder.recordUntilStopped(
                                    maxDurationMs = 4500L,
                                    onAmplitude = { amplitude = it },
                                    shouldStop = { stopFlag }
                                )
                                isRecording = false
                                amplitude = 0f
                                val vec = SpeakerVerifier.extractVoiceprint(pcm)
                                if (vec == null) {
                                    statusText = "Speech too short or quiet. Try again."
                                } else {
                                    samples.add(vec)
                                    if (samples.size >= 3) {
                                        val avg = SpeakerVerifier.averageVoiceprints(samples)
                                        if (avg != null) {
                                            prefs.saveVoiceprint(avg)
                                            prefs.appendAuditLog("VOICEPRINT: Enrolled new owner voiceprint")
                                            enrolled = true
                                            samples.clear()
                                            statusText = "Voiceprint saved! Only your voice can operate OpenSky."
                                        }
                                    } else {
                                        statusText = "Sample ${samples.size}/3 captured. Record ${3 - samples.size} more."
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isRecording) "Stop Recording" else "Record Sample (${samples.size + 1}/3)")
                }

                if (enrolled && !isRecording) {
                    OutlinedButton(
                        onClick = {
                            stopFlag = false
                            isRecording = true
                            statusText = "Say anything for 2-3 seconds to test match..."
                            scope.launch {
                                val pcm = recorder.recordUntilStopped(
                                    maxDurationMs = 3500L,
                                    onAmplitude = { amplitude = it },
                                    shouldStop = { stopFlag }
                                )
                                isRecording = false
                                amplitude = 0f
                                val res = SpeakerVerifier.verify(
                                    pcm,
                                    prefs.getVoiceprint(),
                                    prefs.voiceThreshold
                                )
                                statusText = if (res.verified) {
                                    "ACCEPTED: ${res.reason}"
                                } else {
                                    "REJECTED: ${res.reason}"
                                }
                            }
                        }
                    ) {
                        Text("Test Voice")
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
                    Text("Reset / Delete Voiceprint")
                }
            }
        }
    }
}
