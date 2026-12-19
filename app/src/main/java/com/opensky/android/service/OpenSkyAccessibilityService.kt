package com.opensky.android.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.opensky.android.OpenSkyApp
import com.opensky.android.security.ActionGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class UiNodeSummary(
    val index: Int,
    val label: String,
    val className: String,
    val centerX: Int,
    val centerY: Int,
    val clickable: Boolean,
    val editable: Boolean
)

class OpenSkyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Anti-keylogger guarantee: we NEVER inspect TYPE_VIEW_TEXT_CHANGED or log keystrokes.
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _currentPackage.value = pkg
        }
    }

    override fun onInterrupt() {
        _isConnected.value = false
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        _isConnected.value = false
    }

    fun takeLocalScreenshot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 320): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun scrollDown(): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        return swipe(cx, dm.heightPixels * 0.72f, cx, dm.heightPixels * 0.28f)
    }

    fun scrollUp(): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        return swipe(cx, dm.heightPixels * 0.28f, cx, dm.heightPixels * 0.72f)
    }

    fun inputTextIntoFocused(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        // Never programmatically inject or read inside password fields
        if (focused.isPassword) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /**
     * Builds a token-efficient, privacy-redacted UI snapshot for AI reasoning.
     * Returns empty list if a protected payment/banking app is active under strict lock.
     */
    fun getRedactedUiNodes(maxNodes: Int = 45): Pair<String, List<UiNodeSummary>> {
        val prefs = OpenSkyApp.instance.prefs
        val pkg = rootInActiveWindow?.packageName?.toString() ?: _currentPackage.value
        val guard = ActionGuard.evaluateScreenAccess(pkg, prefs)
        if (guard.risk != com.opensky.android.security.ActionRisk.SAFE) {
            return pkg to emptyList()
        }

        val root = rootInActiveWindow ?: return pkg to emptyList()
        val list = ArrayList<UiNodeSummary>()
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || list.size >= maxNodes) return
            if (ActionGuard.isPasswordNode(node)) {
                // Skip password fields completely
                return
            }
            if (node.isVisibleToUser) {
                val rawText = node.text?.toString() ?: node.contentDescription?.toString() ?: ""
                val safeText = ActionGuard.redactText(rawText, prefs).trim()
                if (safeText.isNotEmpty() || node.isClickable || node.isEditable) {
                    node.getBoundsInScreen(rect)
                    if (rect.width() > 4 && rect.height() > 4) {
                        val label = if (safeText.isNotEmpty()) safeText.take(60) else "[unlabeled]"
                        list.add(
                            UiNodeSummary(
                                index = list.size,
                                label = label,
                                className = node.className?.toString()?.substringAfterLast('.') ?: "View",
                                centerX = rect.centerX(),
                                centerY = rect.centerY(),
                                clickable = node.isClickable,
                                editable = node.isEditable
                            )
                        )
                    }
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
                if (list.size >= maxNodes) break
            }
        }

        traverse(root)
        return pkg to list
    }

    companion object {
        @Volatile
        var instance: OpenSkyAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected

        private val _currentPackage = MutableStateFlow("")
        val currentPackage: StateFlow<String> = _currentPackage
    }
}
