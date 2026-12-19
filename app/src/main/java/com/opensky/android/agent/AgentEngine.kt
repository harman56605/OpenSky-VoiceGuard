package com.opensky.android.agent

import android.content.Context
import com.opensky.android.security.ActionGuard
import com.opensky.android.security.ActionRisk
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.OpenSkyAccessibilityService
import kotlinx.coroutines.delay

sealed class AgentStepOutcome {
    data class Completed(val message: String, val usedAi: Boolean) : AgentStepOutcome()
    data class Blocked(val reason: String) : AgentStepOutcome()
    data class NeedsConfirmation(val prompt: String, val execute: () -> String) : AgentStepOutcome()
}

object AgentEngine {

    private const val MAX_STEPS = 6

    suspend fun runCommand(
        context: Context,
        command: String,
        prefs: SecurePrefs,
        onStepUpdate: (String) -> Unit = {}
    ): AgentStepOutcome {
        // 1. Zero-token local script router first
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

        // 2. Evaluate initial command risk
        val acc = OpenSkyAccessibilityService.instance
        val initialPkg = OpenSkyAccessibilityService.currentPackage.value
        val cmdGuard = ActionGuard.evaluateCommandOrAction(command, initialPkg, prefs)
        if (cmdGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
            prefs.appendAuditLog("BLOCKED_AI: ${cmdGuard.reason}")
            return AgentStepOutcome.Blocked(cmdGuard.reason)
        }
        if (cmdGuard.risk == ActionRisk.NEEDS_CONFIRMATION) {
            prefs.appendAuditLog("RISKY_CMD_HOLD: \"$command\"")
            return AgentStepOutcome.NeedsConfirmation(cmdGuard.reason) {
                "Approved risky command: \"$command\"."
            }
        }

        // 3. Multi-step OpenSky agent loop
        val history = ArrayList<String>()
        var lastOutcomeMsg = "Completed."

        for (step in 1..MAX_STEPS) {
            val currentPkg = OpenSkyAccessibilityService.currentPackage.value
            val (pkg, nodes) = acc?.getRedactedUiNodes() ?: (currentPkg to emptyList())
            val screenGuard = ActionGuard.evaluateScreenAccess(pkg, prefs)
            if (screenGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
                prefs.appendAuditLog("BLOCKED_SCREEN: ${screenGuard.reason}")
                return AgentStepOutcome.Blocked(screenGuard.reason)
            }

            onStepUpdate("Step $step/$MAX_STEPS · Reading screen...")
            val decision = AiClient.decideNextAction(command, pkg, nodes, history, prefs)
                .getOrElse { err ->
                    prefs.appendAuditLog("AI_ERROR: ${err.message}")
                    return AgentStepOutcome.Completed(
                        err.message ?: "AI request failed.",
                        usedAi = true
                    )
                }

            // Guard AI-proposed action
            val actionText = "${decision.action} ${decision.text} ${decision.reason}"
            val aiGuard = ActionGuard.evaluateCommandOrAction(actionText, pkg, prefs)
            if (aiGuard.risk == ActionRisk.BLOCKED_PROTECTED_APP) {
                prefs.appendAuditLog("BLOCKED_AI_ACTION: ${aiGuard.reason}")
                return AgentStepOutcome.Blocked(aiGuard.reason)
            }
            if (aiGuard.risk == ActionRisk.NEEDS_CONFIRMATION) {
                prefs.appendAuditLog("AI_ACTION_HOLD: ${decision.action} (${decision.reason})")
                return AgentStepOutcome.NeedsConfirmation(
                    "Allow ${decision.action}? ${decision.reason}"
                ) {
                    executeDecision(context, acc, decision, prefs)
                }
            }

            if (decision.action == "done" || decision.action == "ask_user") {
                val msg = decision.reason.ifBlank { lastOutcomeMsg }
                prefs.appendAuditLog("AI (${prefs.aiProvider.displayName}): $msg")
                return AgentStepOutcome.Completed(msg, usedAi = true)
            }

            val stepMsg = executeDecision(context, acc, decision, prefs)
            lastOutcomeMsg = stepMsg
            history.add("${decision.action}(${decision.text.ifBlank { "${decision.x},${decision.y}" }})")
            onStepUpdate(stepMsg)
            prefs.appendAuditLog("STEP $step: $stepMsg")

            if (acc == null) {
                return AgentStepOutcome.Completed(stepMsg, usedAi = true)
            }
            delay(650)
        }

        return AgentStepOutcome.Completed(lastOutcomeMsg, usedAi = true)
    }

    private fun executeDecision(
        context: Context,
        acc: OpenSkyAccessibilityService?,
        decision: AiActionDecision,
        prefs: SecurePrefs
    ): String {
        if (decision.action == "open_app" && decision.text.isNotBlank()) {
            return when (val r = LocalCommandRouter.tryHandleLocally(context, "open ${decision.text}", prefs)) {
                is LocalRouteResult.Handled -> r.message
                is LocalRouteResult.Blocked -> r.reason
                is LocalRouteResult.NeedsPermission -> r.message
                LocalRouteResult.NotHandled -> "App \"${decision.text}\" not found."
            }
        }
        if (acc == null) {
            return "Turn on Accessibility Control to run \"${decision.action}\"."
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
        return if (ok) {
            decision.reason.ifBlank { "Executed ${decision.action}" }
        } else {
            "Could not run ${decision.action}"
        }
    }
}
