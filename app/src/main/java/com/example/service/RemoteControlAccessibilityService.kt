package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
enum class RemoteNavAction {
    BACK,
    HOME,
    RECENTS
}

@Serializable
data class RemoteControlCommand(
    val type: String, // TAP, SWIPE, SCROLL, NAV, TEXT, PAUSE, RESUME
    val x: Float = 0f,
    val y: Float = 0f,
    val endX: Float = 0f,
    val endY: Float = 0f,
    val durationMs: Long = 120L,
    val navAction: RemoteNavAction? = null,
    val text: String? = null
)

class RemoteControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isServiceConnected.value = true
        Log.i(TAG, "LinkAccess RemoteControlAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally minimal: we do NOT log, monitor, or harvest screen text or keystrokes.
    }

    override fun onInterrupt() {
        Log.w(TAG, "LinkAccess RemoteControlAccessibilityService interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        _isServiceConnected.value = false
    }

    fun executeCommand(command: RemoteControlCommand): Boolean {
        if (!isAuthorizedForExecution()) {
            Log.w(TAG, "Blocked remote command ${command.type}: session not authorized or device locked")
            return false
        }

        return when (command.type) {
            "TAP" -> performTap(command.x, command.y)
            "SWIPE", "SCROLL" -> performSwipe(
                command.x,
                command.y,
                command.endX,
                command.endY,
                command.durationMs.coerceIn(60L, 1200L)
            )
            "NAV" -> command.navAction?.let { performNav(it) } ?: false
            "TEXT" -> command.text?.let { performTextInput(it) } ?: false
            else -> false
        }
    }

    private fun isAuthorizedForExecution(): Boolean {
        if (!_isRemoteControlAuthorized.value) return false
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        // Never bypass lock screen or interact when device is locked
        if (keyguard?.isKeyguardLocked == true) return false
        return true
    }

    private fun screenDimensions(): Pair<Float, Float> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().toFloat() to bounds.height().toFloat()
        } else {
            @Suppress("DEPRECATION")
            val metrics = android.util.DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
            metrics.widthPixels.toFloat() to metrics.heightPixels.toFloat()
        }
    }

    private fun performTap(normalizedX: Float, normalizedY: Float): Boolean {
        val (width, height) = screenDimensions()
        val px = (normalizedX.coerceIn(0.01f, 0.99f) * width)
        val py = (normalizedY.coerceIn(0.01f, 0.99f) * height)
        val path = Path().apply { moveTo(px, py) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun performSwipe(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        durationMs: Long
    ): Boolean {
        val (width, height) = screenDimensions()
        val x1 = startNormX.coerceIn(0.01f, 0.99f) * width
        val y1 = startNormY.coerceIn(0.01f, 0.99f) * height
        val x2 = endNormX.coerceIn(0.01f, 0.99f) * width
        val y2 = endNormY.coerceIn(0.01f, 0.99f) * height
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun performNav(action: RemoteNavAction): Boolean {
        return when (action) {
            RemoteNavAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteNavAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteNavAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
    }

    private fun performTextInput(text: String): Boolean {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return try {
            if (!focused.isEditable) {
                false
            } else {
                val existingText = focused.text?.toString().orEmpty()
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        existingText + text
                    )
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        } finally {
            focused.recycle()
        }
    }

    companion object {
        private const val TAG = "LinkAccessA11y"

        @Volatile
        private var instance: RemoteControlAccessibilityService? = null

        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        private val _isRemoteControlAuthorized = MutableStateFlow(false)
        val isRemoteControlAuthorized: StateFlow<Boolean> = _isRemoteControlAuthorized.asStateFlow()

        fun setSessionAuthorization(authorized: Boolean) {
            _isRemoteControlAuthorized.value = authorized
        }

        fun dispatchRemoteCommand(command: RemoteControlCommand): Boolean {
            return instance?.executeCommand(command) ?: false
        }
    }
}
