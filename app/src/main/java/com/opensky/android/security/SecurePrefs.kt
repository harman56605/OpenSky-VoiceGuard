package com.opensky.android.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AiProvider(val displayName: String, val defaultModel: String) {
    GEMINI("Google Gemini", "gemini-3.5-flash-lite"),
    OPENAI("OpenAI / ChatGPT", "gpt-4o-mini"),
    OPENROUTER("OpenRouter", "google/gemini-3.5-flash-lite")
}

class SecurePrefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "opensky_secure_vault",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var aiProvider: AiProvider
        get() = AiProvider.entries.firstOrNull {
            it.name == prefs.getString(KEY_PROVIDER, AiProvider.GEMINI.name)
        } ?: AiProvider.GEMINI
        set(value) = prefs.edit().putString(KEY_PROVIDER, value.name).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var modelName: String
        get() = prefs.getString(KEY_MODEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    var requireVoiceVerification: Boolean
        get() = prefs.getBoolean(KEY_VOICE_VERIFY, true)
        set(value) = prefs.edit().putBoolean(KEY_VOICE_VERIFY, value).apply()

    var voiceThreshold: Float
        get() = prefs.getFloat(KEY_VOICE_THRESHOLD, 0.78f)
        set(value) = prefs.edit().putFloat(KEY_VOICE_THRESHOLD, value.coerceIn(0.55f, 0.95f)).apply()

    var biometricForRiskyActions: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_RISKY, true)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC_RISKY, value).apply()

    var strictPaymentLock: Boolean
        get() = prefs.getBoolean(KEY_STRICT_PAYMENT, true)
        set(value) = prefs.edit().putBoolean(KEY_STRICT_PAYMENT, value).apply()

    var redactSensitiveText: Boolean
        get() = prefs.getBoolean(KEY_REDACT_SENSITIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_REDACT_SENSITIVE, value).apply()

    var localRouterEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOCAL_ROUTER, true)
        set(value) = prefs.edit().putBoolean(KEY_LOCAL_ROUTER, value).apply()

    var protectedPackages: Set<String>
        get() {
            val saved = prefs.getStringSet(KEY_PROTECTED_PKGS, null)
            return saved?.toSet() ?: DEFAULT_PAYMENT_PACKAGES
        }
        set(value) = prefs.edit().putStringSet(KEY_PROTECTED_PKGS, value).apply()

    fun saveVoiceprint(vector: FloatArray) {
        val encoded = vector.joinToString(",") { it.toString() }
        prefs.edit().putString(KEY_VOICEPRINT, encoded).apply()
    }

    fun getVoiceprint(): FloatArray? {
        val raw = prefs.getString(KEY_VOICEPRINT, null) ?: return null
        if (raw.isBlank()) return null
        return try {
            raw.split(",").map { it.toFloat() }.toFloatArray()
        } catch (_: Exception) {
            null
        }
    }

    fun clearVoiceprint() {
        prefs.edit().remove(KEY_VOICEPRINT).apply()
    }

    fun hasVoiceprint(): Boolean = getVoiceprint() != null

    fun appendAuditLog(entry: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val current = getAuditLogs().toMutableList()
        current.add(0, "[$time] $entry")
        val trimmed = current.take(40)
        prefs.edit().putString(KEY_AUDIT_LOGS, trimmed.joinToString("\n")).apply()
    }

    fun getAuditLogs(): List<String> {
        val raw = prefs.getString(KEY_AUDIT_LOGS, "") ?: ""
        return if (raw.isBlank()) emptyList() else raw.split("\n")
    }

    fun clearAuditLogs() {
        prefs.edit().remove(KEY_AUDIT_LOGS).apply()
    }

    companion object {
        private const val KEY_PROVIDER = "ai_provider"
        private const val KEY_API_KEY = "ai_api_key"
        private const val KEY_MODEL = "ai_model"
        private const val KEY_VOICE_VERIFY = "voice_verify_enabled"
        private const val KEY_VOICE_THRESHOLD = "voice_threshold"
        private const val KEY_VOICEPRINT = "voiceprint_vector"
        private const val KEY_BIOMETRIC_RISKY = "biometric_risky"
        private const val KEY_STRICT_PAYMENT = "strict_payment_lock"
        private const val KEY_REDACT_SENSITIVE = "redact_sensitive"
        private const val KEY_LOCAL_ROUTER = "local_router_enabled"
        private const val KEY_PROTECTED_PKGS = "protected_packages"
        private const val KEY_AUDIT_LOGS = "audit_logs"

        val DEFAULT_PAYMENT_PACKAGES = setOf(
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.phonepe.app",                        // PhonePe
            "net.one97.paytm",                        // Paytm
            "in.org.npci.upiapp",                     // BHIM UPI
            "com.dreamplug.androidapp",               // CRED
            "com.mobikwik_new",                       // MobiKwik
            "com.freecharge.android",                 // Freecharge
            "com.sbi.lotusintouch",                   // YONO SBI
            "com.snapwork.hdfc",                      // HDFC Bank
            "com.csam.icici.bank.imobile",            // iMobile ICICI
            "com.axis.mobile",                        // Axis Mobile
            "com.msf.kbank.mobile",                   // Kotak
            "com.paypal.android.p2pmobile",           // PayPal
            "com.android.vending"                     // Play Store (purchases)
        )
    }
}
