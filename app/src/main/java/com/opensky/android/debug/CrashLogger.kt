package com.opensky.android.debug

import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogger {
    private const val PREF_NAME = "opensky_crash_logs"
    private const val KEY_LOGS = "event_logs"
    private const val KEY_LAST_CRASH = "last_crash"
    private const val MAX_LINES = 80

    private var appContext: Context? = null

    fun install(context: Context) {
        appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                saveCrash(thread.name, throwable)
            } catch (_: Throwable) {
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
        log("APP_START", "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    fun deviceSummary(): String {
        return "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}"
    }

    fun log(tag: String, message: String) {
        val ctx = appContext ?: return
        try {
            val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val existing = prefs.getString(KEY_LOGS, "").orEmpty()
            val lines = if (existing.isBlank()) mutableListOf() else existing.split("\n").toMutableList()
            lines.add(0, "[$time] [$tag] $message")
            val trimmed = lines.take(MAX_LINES).joinToString("\n")
            prefs.edit().putString(KEY_LOGS, trimmed).apply()
        } catch (_: Throwable) {
        }
    }

    private fun saveCrash(threadName: String, throwable: Throwable) {
        val ctx = appContext ?: return
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val report = buildString {
            appendLine("=== CRASH $time ===")
            appendLine("Device: ${deviceSummary()}")
            appendLine("Thread: $threadName")
            appendLine(sw.toString().take(3500))
        }
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_CRASH, report).commit()
        log("CRASH", "${throwable.javaClass.simpleName}: ${throwable.message}")
    }

    fun getLastCrash(): String {
        val ctx = appContext ?: return ""
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CRASH, "").orEmpty()
    }

    fun getLogs(): String {
        val ctx = appContext ?: return ""
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOGS, "").orEmpty()
    }

    fun getCombinedReport(): String {
        val crash = getLastCrash()
        val logs = getLogs()
        return buildString {
            appendLine("OpenSky VoiceGuard Debug Report")
            appendLine("Device: ${deviceSummary()}")
            appendLine()
            if (crash.isNotBlank()) {
                appendLine(crash)
                appendLine()
            } else {
                appendLine("Last Crash: None recorded")
                appendLine()
            }
            appendLine("=== RECENT LOGS ===")
            appendLine(if (logs.isBlank()) "(empty)" else logs)
        }
    }

    fun clear() {
        val ctx = appContext ?: return
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LOGS)
            .remove(KEY_LAST_CRASH)
            .apply()
    }
}
