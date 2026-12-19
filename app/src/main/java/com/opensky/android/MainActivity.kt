package com.opensky.android

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.opensky.android.ui.AiSettingsScreen
import com.opensky.android.ui.MainScreen
import com.opensky.android.ui.SecuritySettingsScreen
import com.opensky.android.ui.VoiceEnrollScreen

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = OpenSkyApp.instance.prefs

        setContent {
            MaterialTheme {
                var tab by remember { mutableIntStateOf(0) }
                val tabs = listOf(
                    "Home" to Icons.Default.Home,
                    "Voice ID" to Icons.Default.Mic,
                    "Security" to Icons.Default.Lock,
                    "AI & API" to Icons.Default.Settings
                )

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            tabs.forEachIndexed { index, (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == index,
                                    onClick = { tab = index },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding)) {
                        when (tab) {
                            0 -> MainScreen(prefs)
                            1 -> VoiceEnrollScreen(prefs)
                            2 -> SecuritySettingsScreen(prefs)
                            3 -> AiSettingsScreen(prefs)
                        }
                    }
                }
            }
        }
    }
}
