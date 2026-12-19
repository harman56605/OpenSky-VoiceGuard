package com.opensky.android.security

import android.view.accessibility.AccessibilityNodeInfo

enum class ActionRisk {
    SAFE,
    NEEDS_CONFIRMATION,
    BLOCKED_PROTECTED_APP
}

data class GuardDecision(
    val risk: ActionRisk,
    val reason: String
)

object ActionGuard {

    private val riskyKeywords = listOf(
        "pay", "payment", "send money", "transfer", "upi", "bhim", "gpay",
        "phonepe", "paytm", "checkout", "buy now", "place order", "confirm",
        "delete", "uninstall", "erase", "factory reset", "format",
        "password", "passcode", "pin", "otp", "cvv", "bank", "paise", "bhejo"
    )

    private val otpRegex = Regex("\\b\\d{4,8}\\b")
    private val cardRegex = Regex("\\b(?:\\d[ -]*?){13,19}\\b")

    fun isProtectedApp(packageName: String?, prefs: SecurePrefs): Boolean {
        if (packageName.isNullOrBlank()) return false
        return prefs.protectedPackages.contains(packageName)
    }

    fun evaluateScreenAccess(currentPackage: String?, prefs: SecurePrefs): GuardDecision {
        if (isProtectedApp(currentPackage, prefs) && prefs.strictPaymentLock) {
            return GuardDecision(
                ActionRisk.BLOCKED_PROTECTED_APP,
                "Protected payment/banking app ($currentPackage) is active. AI screen reading is locked."
            )
        }
        return GuardDecision(ActionRisk.SAFE, "Screen access allowed")
    }

    fun evaluateCommandOrAction(
        text: String,
        targetPackage: String?,
        prefs: SecurePrefs
    ): GuardDecision {
        if (isProtectedApp(targetPackage, prefs)) {
            return if (prefs.strictPaymentLock) {
                GuardDecision(
                    ActionRisk.BLOCKED_PROTECTED_APP,
                    "Blocked: $targetPackage is in Protected Payment/Security Apps."
                )
            } else {
                GuardDecision(
                    ActionRisk.NEEDS_CONFIRMATION,
                    "Permission required to interact with protected app: $targetPackage"
                )
            }
        }

        val lower = text.lowercase()
        val matched = riskyKeywords.firstOrNull { lower.contains(it) }
        if (matched != null) {
            return GuardDecision(
                ActionRisk.NEEDS_CONFIRMATION,
                "Risky action detected (\"$matched\"). User permission required."
            )
        }
        return GuardDecision(ActionRisk.SAFE, "Safe action")
    }

    fun redactText(raw: String?, prefs: SecurePrefs): String {
        if (raw.isNullOrBlank()) return ""
        if (!prefs.redactSensitiveText) return raw
        var cleaned = raw.replace(cardRegex, "[CARD_REDACTED]")
        // Redact standalone 4-8 digit codes when near sensitive context or in general
        if (cleaned.contains("otp", ignoreCase = true) ||
            cleaned.contains("code", ignoreCase = true) ||
            cleaned.contains("pin", ignoreCase = true)
        ) {
            cleaned = cleaned.replace(otpRegex, "[CODE_REDACTED]")
        }
        return cleaned
    }

    fun isPasswordNode(node: AccessibilityNodeInfo): Boolean {
        return node.isPassword
    }
}
