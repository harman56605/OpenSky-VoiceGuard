package com.opensky.android.agent

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import com.opensky.android.security.ActionGuard
import com.opensky.android.security.ActionRisk
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.OpenSkyAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class LocalRouteResult {
    data class Handled(val message: String) : LocalRouteResult()
    data class NeedsPermission(val message: String, val pendingAction: () -> String) : LocalRouteResult()
    data class Blocked(val reason: String) : LocalRouteResult()
    data object NotHandled : LocalRouteResult()
}

object LocalCommandRouter {

    fun tryHandleLocally(
        context: Context,
        rawCommand: String,
        prefs: SecurePrefs
    ): LocalRouteResult {
        if (!prefs.localRouterEnabled) return LocalRouteResult.NotHandled
        val cmd = rawCommand.trim().lowercase(Locale.getDefault())
        val acc = OpenSkyAccessibilityService.instance

        // 1. Screenshot (0 tokens)
        if (cmd.contains("screenshot") || cmd.contains("screen shot") || cmd.contains("screen capture")) {
            if (acc == null) {
                return LocalRouteResult.Handled("Enable Accessibility Service first to take screenshots.")
            }
            val ok = acc.takeLocalScreenshot()
            return LocalRouteResult.Handled(
                if (ok) "Screenshot taken locally (0 AI tokens used)." else "Screenshot action failed."
            )
        }

        // 2. Flashlight / Torch (0 tokens)
        if (cmd.contains("torch") || cmd.contains("flashlight") || cmd.contains("flash light")) {
            val turnOn = cmd.contains("on") || cmd.contains("jalao") || cmd.contains("chalu") || !cmd.contains("off") && !cmd.contains("band")
            val ok = setTorch(context, turnOn)
            return LocalRouteResult.Handled(
                if (ok) "Flashlight turned ${if (turnOn) "ON" else "OFF"} locally (0 AI tokens)."
                else "Flashlight not available on this device."
            )
        }

        // 3. Volume controls (0 tokens)
        if (cmd.contains("volume") || cmd.contains("awaaz") || cmd.contains("awaz")) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            return when {
                cmd.contains("up") || cmd.contains("badhao") || cmd.contains("increase") || cmd.contains("jyada") -> {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    LocalRouteResult.Handled("Volume increased locally (0 AI tokens).")
                }
                cmd.contains("down") || cmd.contains("kam") || cmd.contains("decrease") -> {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    LocalRouteResult.Handled("Volume decreased locally (0 AI tokens).")
                }
                cmd.contains("mute") || cmd.contains("silent") || cmd.contains("band") -> {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    LocalRouteResult.Handled("Media muted locally (0 AI tokens).")
                }
                else -> LocalRouteResult.NotHandled
            }
        }

        // 4. Navigation & System Actions (0 tokens)
        if (cmd == "home" || cmd == "go home" || cmd == "home jao") {
            return if (acc?.pressHome() == true) LocalRouteResult.Handled("Navigated Home (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service for Home navigation.")
        }
        if (cmd == "back" || cmd == "go back" || cmd == "peeche jao") {
            return if (acc?.pressBack() == true) LocalRouteResult.Handled("Pressed Back (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service for Back navigation.")
        }
        if (cmd.contains("recent apps") || cmd == "recents") {
            return if (acc?.openRecents() == true) LocalRouteResult.Handled("Opened Recent Apps (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service.")
        }
        if (cmd.contains("notification")) {
            return if (acc?.openNotifications() == true) LocalRouteResult.Handled("Opened Notifications (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service.")
        }
        if (cmd.contains("quick settings")) {
            return if (acc?.openQuickSettings() == true) LocalRouteResult.Handled("Opened Quick Settings (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service.")
        }
        if (cmd == "lock screen" || cmd == "phone lock karo" || cmd == "lock phone") {
            return LocalRouteResult.NeedsPermission("Confirm locking the screen?") {
                if (acc?.lockScreen() == true) "Screen locked." else "Enable Accessibility Service."
            }
        }

        // 5. Scroll (0 tokens)
        if (cmd == "scroll down" || cmd == "neeche scroll" || cmd == "neeche jao") {
            return if (acc?.scrollDown() == true) LocalRouteResult.Handled("Scrolled down (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service to scroll.")
        }
        if (cmd == "scroll up" || cmd == "upar scroll" || cmd == "upar jao") {
            return if (acc?.scrollUp() == true) LocalRouteResult.Handled("Scrolled up (0 tokens).")
            else LocalRouteResult.Handled("Enable Accessibility Service to scroll.")
        }

        // 6. Battery & Time (0 tokens)
        if (cmd.contains("battery")) {
            val ifilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val batteryStatus = context.registerReceiver(null, ifilter)
            val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
            return LocalRouteResult.Handled("Battery level: $pct% (0 AI tokens).")
        }
        if (cmd == "time" || cmd.contains("what time") || cmd.contains("time kya") || cmd.contains("kitne baje")) {
            val now = SimpleDateFormat("hh:mm a, EEE dd MMM", Locale.getDefault()).format(Date())
            return LocalRouteResult.Handled("Current time: $now (0 AI tokens).")
        }

        // 7. Open App locally ("open youtube", "whatsapp kholo")
        val appQuery = extractAppQuery(cmd)
        if (appQuery != null) {
            val match = findInstalledApp(context, appQuery)
            if (match != null) {
                val (label, pkg) = match
                val decision = ActionGuard.evaluateCommandOrAction(cmd, pkg, prefs)
                return when (decision.risk) {
                    ActionRisk.BLOCKED_PROTECTED_APP -> LocalRouteResult.Blocked(decision.reason)
                    ActionRisk.NEEDS_CONFIRMATION -> LocalRouteResult.NeedsPermission(
                        "Open protected app \"$label\" ($pkg)?"
                    ) {
                        launchApp(context, pkg, label)
                    }
                    ActionRisk.SAFE -> LocalRouteResult.Handled(launchApp(context, pkg, label))
                }
            }
        }

        return LocalRouteResult.NotHandled
    }

    private fun extractAppQuery(cmd: String): String? {
        return when {
            cmd.startsWith("open ") -> cmd.removePrefix("open ").trim()
            cmd.startsWith("launch ") -> cmd.removePrefix("launch ").trim()
            cmd.endsWith(" kholo") -> cmd.removeSuffix(" kholo").trim()
            cmd.endsWith(" open karo") -> cmd.removeSuffix(" open karo").trim()
            else -> null
        }?.takeIf { it.isNotBlank() }
    }

    private fun findInstalledApp(context: Context, query: String): Pair<String, String>? {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString()
            if (label.equals(query, ignoreCase = true) || label.lowercase().contains(query)) {
                return label to ri.activityInfo.packageName
            }
        }
        return null
    }

    private fun launchApp(context: Context, pkg: String, label: String): String {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return "Cannot launch $label"
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return "Opened $label locally (0 AI tokens)."
    }

    private fun setTorch(context: Context, enabled: Boolean): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return false
            cm.setTorchMode(id, enabled)
            true
        } catch (_: Exception) {
            false
        }
    }
}
