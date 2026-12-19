package com.opensky.android.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.opensky.android.OpenSkyApp
import com.opensky.android.agent.AgentEngine
import com.opensky.android.agent.AgentStepOutcome
import com.opensky.android.debug.CrashLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Draggable OpenSky/Skydive-style floating pill bar that sits on top of every app.
 */
class FloatingBarService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var expandedPanel: LinearLayout? = null
    private var statusView: TextView? = null
    private var inputView: EditText? = null
    private var params: WindowManager.LayoutParams? = null
    private var isExpanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(72)
        }
        params = lp

        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#F222365F"), Color.parseColor("#F5101C3A"))
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), Color.parseColor("#33FFFFFF"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        // Top pill row (always visible)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orb = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#268BFF"), Color.parseColor("#3844DF"))
            ).apply {
                shape = GradientDrawable.OVAL
            }
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginEnd = dp(8)
            }
        }

        val title = TextView(this).apply {
            text = "Opensky"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, dp(10), 0)
        }

        val toggleBtn = Button(this).apply {
            text = "Ask"
            setTextColor(Color.parseColor("#0A2350"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(10), dp(2), dp(10), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(30)
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                toggleExpanded()
            }
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#B8C9DCF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener { stopSelf() }
        }

        topRow.addView(orb)
        topRow.addView(title)
        topRow.addView(toggleBtn)
        topRow.addView(closeBtn)

        // Expanded sheet panel
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(2))
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val edit = EditText(this).apply {
            hint = "Ask Opensky…"
            setHintTextColor(Color.parseColor("#B8C9DCF8"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(true)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#9904102C"))
                cornerRadius = dp(10).toFloat()
            }
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(190), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
        }
        inputView = edit

        val runBtn = Button(this).apply {
            text = "Run"
            isAllCaps = false
            setTextColor(Color.parseColor("#0A2350"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
            setOnClickListener {
                val cmd = edit.text?.toString().orEmpty().trim()
                if (cmd.isNotEmpty()) {
                    edit.setText("")
                    runOverlayCommand(cmd)
                }
            }
        }

        inputRow.addView(edit)
        inputRow.addView(runBtn)

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(4))
        }
        listOf("Screenshot", "Torch", "Back", "Home").forEach { label ->
            val chip = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1CFFFFFF"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#22FFFFFF"))
                }
                setPadding(dp(8), dp(4), dp(8), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener { runOverlayCommand(label) }
            }
            quickRow.addView(chip)
        }

        val status = TextView(this).apply {
            text = "Ready over any app."
            setTextColor(Color.parseColor("#D9D3E3FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, 0)
            maxLines = 4
        }
        statusView = status

        panel.addView(inputRow)
        panel.addView(quickRow)
        panel.addView(status)
        expandedPanel = panel

        container.addView(topRow)
        container.addView(panel)

        // Make top bar draggable
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        topRow.setOnTouchListener { _, event ->
            val cur = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = cur.x
                    initialY = cur.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    cur.x = initialX + (event.rawX - initialTouchX).toInt()
                    cur.y = initialY + (event.rawY - initialTouchY).toInt()
                    try {
                        windowManager?.updateViewLayout(container, cur)
                    } catch (_: Throwable) {}
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(container, lp)
            rootView = container
            _isRunning.value = true
            CrashLogger.log("OVERLAY", "FloatingBarService started")
        } catch (t: Throwable) {
            CrashLogger.log("OVERLAY_ERR", "${t.javaClass.simpleName}: ${t.message}")
            stopSelf()
        }
    }

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        expandedPanel?.visibility = if (isExpanded) View.VISIBLE else View.GONE
        val cur = params ?: return
        val v = rootView ?: return
        cur.flags = if (isExpanded) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager?.updateViewLayout(v, cur)
        } catch (_: Throwable) {}
    }

    private fun runOverlayCommand(cmd: String) {
        statusView?.text = "Working: $cmd..."
        scope.launch {
            try {
                val prefs = OpenSkyApp.instance.prefs
                when (val outcome = AgentEngine.runCommand(this@FloatingBarService, cmd, prefs) { step ->
                    statusView?.text = step
                }) {
                    is AgentStepOutcome.Completed -> {
                        val tag = if (outcome.usedAi) "Opensky" else "Local"
                        statusView?.text = "$tag · ${outcome.message}"
                    }
                    is AgentStepOutcome.Blocked -> {
                        statusView?.text = "Blocked: ${outcome.reason}"
                    }
                    is AgentStepOutcome.NeedsConfirmation -> {
                        statusView?.text = "Needs approval in app: ${outcome.prompt}"
                    }
                }
            } catch (t: Throwable) {
                CrashLogger.log("OVERLAY_CMD_ERR", "${t.javaClass.simpleName}: ${t.message}")
                statusView?.text = "Error: ${t.message}"
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _isRunning.value = false
        scope.cancel()
        try {
            rootView?.let { windowManager?.removeView(it) }
        } catch (_: Throwable) {}
        rootView = null
        CrashLogger.log("OVERLAY", "FloatingBarService stopped")
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning
    }
}
