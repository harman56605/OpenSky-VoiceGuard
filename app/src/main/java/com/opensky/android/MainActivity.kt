package com.opensky.android

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.opensky.android.ui.AiSettingsScreen
import com.opensky.android.ui.LogsScreen
import com.opensky.android.ui.MainScreen
import com.opensky.android.ui.SecuritySettingsScreen
import com.opensky.android.ui.VoiceEnrollScreen
import com.opensky.android.ui.theme.OpenSkyColors
import com.opensky.android.ui.theme.OpenSkyTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = OpenSkyApp.instance.prefs

        setContent {
            OpenSkyTheme {
                var tab by remember { mutableIntStateOf(0) }
                val tabs = listOf(
                    "Bar" to Icons.Default.Home,
                    "Voice" to Icons.Default.Mic,
                    "Security" to Icons.Default.Lock,
                    "Settings" to Icons.Default.Settings,
                    "Logs" to Icons.Default.BugReport
                )

                Scaffold(
                    containerColor = OpenSkyColors.SurfaceBottom,
                    bottomBar = {
                        NavigationBar(
                            containerColor = OpenSkyColors.SurfaceSolid,
                            contentColor = OpenSkyColors.Text
                        ) {
                            tabs.forEachIndexed { index, (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == index,
                                    onClick = { tab = index },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = OpenSkyColors.OnLight,
                                        selectedTextColor = OpenSkyColors.Text,
                                        indicatorColor = OpenSkyColors.Primary,
                                        unselectedIconColor = OpenSkyColors.Text3,
                                        unselectedTextColor = OpenSkyColors.Text3
                                    )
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
                            4 -> LogsScreen()
                        }
                    }
                }
            }
        }
    }
}
