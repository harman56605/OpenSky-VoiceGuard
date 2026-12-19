package com.opensky.android.agent

import android.content.Context
import com.opensky.android.security.ActionGuard
import com.opensky.android.security.ActionRisk
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.OpenSkyAccessibilityService

sealed class AgentStepOutcome {
    data class Completed(val message: String, val usedAi: Boolean) : AgentStepOutcome()
    data class Blocked(val reason: String) : AgentStepOutcome()
    data class NeedsConfirmation(val prompt: String, val execute: () -> String) : AgentStepOutcome()
}

object AgentEngine {

    suspend fun runCommand(
        context: Context,
        command: String,
        prefs: SecurePrefs
    ): AgentStepOutcome {
        // 1. Always try zero-token local script router first
        when (val local = LocalCommandRouter.tryHandleLocally(context, command, prefs)) {
            is LocalRouteResult.Handled -> {
                prefs.appendAuditLog("LOCAL (0 tokens): \"$command\" -> ${local.message}")
                return AgentStepOutcome.Completed(local.message, usedAi = false)
            }
            is LocalRouteResult.Blocked -> {
                prefs.appendAuditLog("BLOCKED: \"$command\" -> ${local.reason}")
                return AgentStepOutcome.Blocked(local.reason)
            }
            is LocalRouteResult.NeedsPermission -> {
                prefs.appendAuditLog("PERMISSION_REQ: \"$command\"")
                return AgentStepOutcome.NeedsConfirmation(local.message, local.pendingAction)
            }
            LocalRouteResult.NotHandled -> Unit
        }

        // 2. Evaluate command risk before invoking AI
        val acc = OpenSkyAccessibilityService.instance
        val currentPkg = OpenSkyAccessibilityService.currentPackage.value
        val cmdGuard = ActionGuard.evaluateCommandOrAction(command, currentPkg, prefs)
        if (cmdGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
            prefs.appendAuditLog("BLOCKED_AI: ${cmdGuard.reason}")
            return AgentStepOutcome.Blocked(cmdGuard.reason)
        }
        if (cmdGuard.risk == ActionRisk.NEEDS_CONFIRMATION) {
            prefs.appendAuditLog("RISKY_CMD_HOLD: \"$command\"")
            return AgentStepOutcome.NeedsConfirmation(cmdGuard.reason) {
                "Approved risky command: \"$command\". (Run again or continue safely.)"
            }
        }

        // 3. Get redacted UI nodes (protected apps & password fields are automatically stripped)
        val (pkg, nodes) = acc?.getRedactedUiNodes() ?: (currentPkg to emptyList())
        val screenGuard = ActionGuard.evaluateScreenAccess(pkg, prefs)
        if (screenGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
            prefs.appendAuditLog("BLOCKED_SCREEN: ${screenGuard.reason}")
            return AgentStepOutcome.Blocked(screenGuard.reason)
        }

        // 4. Call configured AI API (Gemini / OpenAI / OpenRouter)
        val decisionResult = AiClient.decideNextAction(command, pkg, nodes, prefs)
        val decision = decisionResult.getOrElse { err ->
            prefs.appendAuditLog("AI_ERROR: ${err.message}")
            return AgentStepOutcome.Completed("AI Error: ${err.message}", usedAi = true)
        }

        // 5. Guard AI-proposed action (AI cannot grant itself permission!)
        val actionText = "${decision.action} ${decision.text} ${decision.reason}"
        val aiGuard = ActionGuard.evaluateCommandOrAction(actionText, pkg, prefs)
        if (aiGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
            prefs.appendAuditLog("BLOCKED_AI_ACTION: ${aiGuard.reason}")
            return AgentStepOutcome.Blocked(aiGuard.reason)
        }
        if (aiGuard.risk == ActionRisk.NEEDS_CONFIRMATION) {
            prefs.appendAuditLog("AI_ACTION_HOLD: ${decision.action} (${decision.reason})")
            return AgentStepOutcome.NeedsConfirmation(
                "AI wants to run \"${decision.action}\": ${decision.reason}"
            ) {
                executeDecision(acc, decision)
            }
        }

        val resultMsg = executeDecision(acc, decision)
        prefs.appendAuditLog("AI (${prefs.aiProvider.displayName}): ${decision.action} -> $resultMsg")
        return AgentStepOutcome.Completed(resultMsg, usedAi = true)
    }

    private fun executeDecision(
        acc: OpenSkyAccessibilityService?,
        decision: AiActionDecision
    ): String {
        if (decision.action == "done" || decision.action == "ask_user") {
            return decision.reason.ifBlank { "Completed." }
        }
        if (acc == null) {
            return "AI suggested \"${decision.action}\" (${decision.reason}), but Accessibility Service is off."
        }
        val ok = when (decision.action) {
            "tap" -> acc.tapAt(decision.x.toFloat(), decision.y.toFloat())
            "type" -> acc.inputTextIntoFocused(decision.text)
            "scroll_down" -> acc.scrollDown()
            "scroll_up" -> acc.scrollUp()
            "back" -> acc.pressBack()
            "home" -> acc.pressHome()
            else -> false
        }
        return if (ok) "${decision.action}: ${decision.reason}" else "Could not execute ${decision.action}"
    }
}
