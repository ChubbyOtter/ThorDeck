package com.thordeck.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.thordeck.app.data.BootAutoLauncher
import com.thordeck.app.data.ScreenshotManager
import com.thordeck.app.gamepad.ActionKind
import com.thordeck.app.gamepad.GamepadButton
import com.thordeck.app.gamepad.GamepadProfileStore
import com.thordeck.app.gamepad.KeyInjectionEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class ThorDeckAccessibilityService : AccessibilityService() {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clearHighlightRunnable = Runnable { _lastPressedButton.value = null }
    private val activeStickRepeats = mutableMapOf<GamepadButton, Runnable>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isEnabled.value = true
        GamepadProfileStore.ensureLoaded(this)
        KeyInjectionEngine.init()
        KeyInjectionEngine.setStickEventListener { button, isDown ->
            mainHandler.post { handleAnalogStickEvent(button, isDown) }
        }
        refreshTopDisplayPackage()
        BootAutoLauncher.launchOnSecondaryIfNeeded(this, delayMs = 2_500L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            refreshTopDisplayPackage(fallbackPackage = event.packageName?.toString())
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Never re-intercept synthetic virtual keyboard events
        if (event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) return false

        val button = GamepadButton.fromKeyCode(event.keyCode) ?: return false

        if (event.action == KeyEvent.ACTION_DOWN) {
            _lastPressedButton.value = button
            mainHandler.removeCallbacks(clearHighlightRunnable)
            mainHandler.postDelayed(clearHighlightRunnable, 450L)
        }

        // Refresh active Display 0 package right before resolving in case a window transition just finished
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            refreshTopDisplayPackage()
        }

        val topPkg = _activeTopAppPackage.value
        val profile = GamepadProfileStore.resolveProfileForPackage(topPkg) ?: return false
        val action = profile.mappings[button] ?: return false

        // Avoid needless re-injection if mapping a key to the exact same key with no modifiers
        if (action.kind == ActionKind.KEY_EVENT &&
            action.keyCode == event.keyCode &&
            action.metaState == 0
        ) {
            return false
        }

        return KeyInjectionEngine.dispatchMappedAction(
            context = this,
            action = action,
            keyAction = event.action,
            repeatCount = event.repeatCount,
            targetDisplayId = Display.DEFAULT_DISPLAY
        )
    }

    override fun onInterrupt() = Unit

    private fun handleAnalogStickEvent(button: GamepadButton, isDown: Boolean) {
        // Cancel any previous repeat loop for this stick direction
        activeStickRepeats.remove(button)?.let { mainHandler.removeCallbacks(it) }

        if (isDown) {
            _lastPressedButton.value = button
            mainHandler.removeCallbacks(clearHighlightRunnable)
            mainHandler.postDelayed(clearHighlightRunnable, 450L)
            refreshTopDisplayPackage()
        }

        val topPkg = _activeTopAppPackage.value
        val profile = GamepadProfileStore.resolveProfileForPackage(topPkg) ?: return
        val action = profile.mappings[button] ?: return

        val keyAction = if (isDown) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        KeyInjectionEngine.dispatchMappedAction(
            context = this,
            action = action,
            keyAction = keyAction,
            repeatCount = 0,
            targetDisplayId = Display.DEFAULT_DISPLAY
        )

        if (isDown && (action.kind == ActionKind.KEY_EVENT || action.kind == ActionKind.SCROLL || action.kind == ActionKind.VOLUME)) {
            val initialDelay = if (action.kind == ActionKind.SCROLL) 200L else 360L
            val repeatInterval = if (action.kind == ActionKind.SCROLL) 70L else 75L
            var repeatCount = 1
            val repeatRunnable = object : Runnable {
                override fun run() {
                    val currentProfile = GamepadProfileStore.resolveProfileForPackage(_activeTopAppPackage.value)
                    val currentAction = currentProfile?.mappings?.get(button)
                    if (currentAction == null) {
                        activeStickRepeats.remove(button)
                        return
                    }
                    KeyInjectionEngine.dispatchMappedAction(
                        context = this@ThorDeckAccessibilityService,
                        action = currentAction,
                        keyAction = KeyEvent.ACTION_DOWN,
                        repeatCount = repeatCount++,
                        targetDisplayId = Display.DEFAULT_DISPLAY
                    )
                    mainHandler.postDelayed(this, repeatInterval)
                }
            }
            activeStickRepeats[button] = repeatRunnable
            mainHandler.postDelayed(repeatRunnable, initialDelay)
        }
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            _isEnabled.value = false
        }
        KeyInjectionEngine.setStickEventListener(null)
        activeStickRepeats.clear()
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdown()
        super.onDestroy()
    }

    fun refreshTopDisplayPackage(fallbackPackage: String? = null) {
        val detected = findTopScreenForegroundPackage()
        if (detected != null) {
            if (_activeTopAppPackage.value != detected) {
                _activeTopAppPackage.value = detected
            }
            return
        }
        // Only use fallback if it's a real user app (not IME, SystemUI, or ThorDeck itself)
        if (!fallbackPackage.isNullOrBlank() && fallbackPackage !in IGNORED_PACKAGES) {
            if (_activeTopAppPackage.value != fallbackPackage) {
                _activeTopAppPackage.value = fallbackPackage
            }
        }
    }

    private fun findTopScreenForegroundPackage(): String? {
        return runCatching {
            val allDisplayWindows = windowsOnAllDisplays
            val topWindows = allDisplayWindows.get(Display.DEFAULT_DISPLAY) ?: return null

            // Prefer the highest-layer TYPE_APPLICATION window on Display 0 (Top Screen)
            val appWindows = topWindows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }

            for (window in appWindows) {
                val pkg = window.root?.packageName?.toString()
                if (!pkg.isNullOrBlank() && pkg !in IGNORED_PACKAGES) {
                    return pkg
                }
            }
            null
        }.getOrNull()
    }

    fun triggerRecents(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    fun takeDisplayScreenshot(
        displayId: Int,
        displayTag: String,
        onResult: (Result<String>) -> Unit
    ) {
        try {
            takeScreenshot(
                displayId,
                ioExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hardwareBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                                ?: throw IllegalStateException("Failed to wrap screenshot buffer")
                            val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()

                            val pngBytes = ByteArrayOutputStream().use { baos ->
                                softBitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                baos.toByteArray()
                            }
                            softBitmap.recycle()

                            val fileName = ScreenshotManager.savePngToGallery(
                                context = applicationContext,
                                pngBytes = pngBytes,
                                displayTag = displayTag
                            )
                            mainHandler.post { onResult(Result.success(fileName)) }
                        } catch (t: Throwable) {
                            mainHandler.post { onResult(Result.failure(t)) }
                        } finally {
                            hardwareBuffer.close()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val reason = when (errorCode) {
                            ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "Invalid display ID ($displayId)"
                            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Wait a moment before next shot"
                            ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "Screenshot access denied"
                            else -> "Screenshot failed (code $errorCode)"
                        }
                        mainHandler.post { onResult(Result.failure(IllegalStateException(reason))) }
                    }
                }
            )
        } catch (t: Throwable) {
            mainHandler.post { onResult(Result.failure(t)) }
        }
    }

    companion object {
        private val IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "com.thordeck.app"
        )

        @Volatile
        var instance: ThorDeckAccessibilityService? = null
            private set

        private val _isEnabled = MutableStateFlow(false)
        val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

        private val _activeTopAppPackage = MutableStateFlow<String?>(null)
        val activeTopAppPackage: StateFlow<String?> = _activeTopAppPackage.asStateFlow()

        private val _lastPressedButton = MutableStateFlow<GamepadButton?>(null)
        val lastPressedButton: StateFlow<GamepadButton?> = _lastPressedButton.asStateFlow()
    }
}
