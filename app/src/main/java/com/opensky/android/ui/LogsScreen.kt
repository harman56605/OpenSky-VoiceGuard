package com.opensky.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opensky.android.debug.CrashLogger
import com.opensky.android.ui.theme.OpenSkyColors

@Composable
fun LogsScreen() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashLogger.getCombinedReport()) }
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenSkyColors.NightSkyBrush)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Crash & Debug Logs",
            color = OpenSkyColors.Text,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            CrashLogger.deviceSummary(),
            color = OpenSkyColors.Ice,
            fontSize = 13.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OpenSky Logs", report))
                    copiedNotice = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = OpenSkyColors.Primary,
                    contentColor = OpenSkyColors.OnLight
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (copiedNotice) "Copied" else "Copy report")
            }

            OutlinedButton(
                onClick = {
                    report = CrashLogger.getCombinedReport()
                    copiedNotice = false
                }
            ) {
                Text("Refresh", color = OpenSkyColors.Text)
            }

            OutlinedButton(
                onClick = {
                    CrashLogger.clear()
                    report = CrashLogger.getCombinedReport()
                    copiedNotice = false
                }
            ) {
                Text("Clear", color = OpenSkyColors.Stop)
            }
        }

        Surface(
            color = OpenSkyColors.Well,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, OpenSkyColors.Line, RoundedCornerShape(14.dp))
        ) {
            Text(
                text = report,
                color = OpenSkyColors.Text2,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(12.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}
