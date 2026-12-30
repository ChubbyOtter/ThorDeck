package com.thordeck.app.gamepad

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.IBinder
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import com.thordeck.app.daemon.ThorInputDaemon
import com.thordeck.app.data.DeckActions
import com.thordeck.app.data.ScreenshotManager
import com.thordeck.app.service.ThorDeckAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.lang.reflect.Method
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

data class InjectorStatus(
    val activeBackend: InjectionBackend = InjectionBackend.NATIVE_ONLY,
    val shizukuRunning: Boolean = false,
    val shizukuPermissionGranted: Boolean = false,
    val daemonConnected: Boolean = false
)

/**
 * Unified zero-IME-impact key & action injector for Thor Deck:
 * 1. Native Android APIs for System/Media/Volume (zero setup).
 * 2. Shizuku IInputManager binder wrapper if Shizuku is running & granted.
 * 3. Local loopback ADB shell helper (ThorInputDaemon on 127.0.0.1:47621) fallback.
 */
object KeyInjectionEngine {

    private const val SHIZUKU_REQUEST_CODE = 4207

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val _status = MutableStateFlow(InjectorStatus())
    val status: StateFlow<InjectorStatus> = _status.asStateFlow()

    @Volatile
    private var shizukuListenersRegistered = false

    @Volatile
    private var stickListenerThreadStarted = false

    @Volatile
    private var stickCallback: ((GamepadButton, Boolean) -> Unit)? = null

    // Persistent loopback socket to ThorInputDaemon
    private var daemonSocket: Socket? = null
    private var daemonOut: PrintWriter? = null
    private var daemonIn: BufferedReader? = null

    // Cached reflective Shizuku IInputManager
    private var shizukuInputManager: Any? = null
    private var shizukuInjectMethod: Method? = null
    private var setDisplayIdMethod: Method? = runCatching {
        KeyEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }.getOrNull()
    private var setMotionDisplayIdMethod: Method? = runCatching {
        MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }.getOrNull()

    fun init() {
        if (!shizukuListenersRegistered) {
            shizukuListenersRegistered = true
            runCatching {
                Shizuku.addBinderReceivedListenerSticky { refreshStatus() }
                Shizuku.addBinderDeadListener {
                    shizukuInputManager = null
                    shizukuInjectMethod = null
                    refreshStatus()
                }
                Shizuku.addRequestPermissionResultListener { requestCode, _ ->
                    if (requestCode == SHIZUKU_REQUEST_CODE) {
                        shizukuInputManager = null
                        refreshStatus()
                    }
                }
            }
        }
        ensureStickListenerStarted()
        refreshStatus()
    }

    fun setStickEventListener(listener: ((GamepadButton, Boolean) -> Unit)?) {
        stickCallback = listener
        ensureStickListenerStarted()
    }

    private fun ensureStickListenerStarted() {
        if (stickListenerThreadStarted) return
        synchronized(this) {
            if (stickListenerThreadStarted) return
            stickListenerThreadStarted = true
            Thread({
                while (true) {
                    try {
                        Socket().use { s ->
                            s.connect(InetSocketAddress("127.0.0.1", ThorInputDaemon.PORT), 1000)
                            s.tcpNoDelay = true
                            val out = PrintWriter(OutputStreamWriter(s.getOutputStream()), true)
                            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                            out.println("SUBSCRIBE_STICKS")
                            var line: String?
                            while (reader.readLine().also { line = it } != null) {
                                val text = line?.trim().orEmpty()
                                if (text.startsWith("STICK ")) {
                                    val parts = text.split(" ")
                                    if (parts.size >= 3) {
                                        val btn = runCatching { GamepadButton.valueOf(parts[1]) }.getOrNull()
                                        val down = parts[2] == "1"
                                        if (btn != null) {
                                            stickCallback?.invoke(btn, down)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        // Daemon not running yet; retry gently
                    }
                    try {
                        Thread.sleep(2_500L)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                }
            }, "ThorStickClient").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun requestShizukuPermission(): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
                return true
            }
            Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
            true
        }.getOrDefault(false)
    }

    fun refreshStatus() {
        ioExecutor.execute {
            val shizukuAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            val shizukuGranted = shizukuAlive && runCatching {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)

            val daemonAlive = pingDaemon()

            val backend = when {
                shizukuGranted -> InjectionBackend.SHIZUKU
                daemonAlive -> InjectionBackend.ADB_DAEMON
                else -> InjectionBackend.NATIVE_ONLY
            }

            _status.value = InjectorStatus(
                activeBackend = backend,
                shizukuRunning = shizukuAlive,
                shizukuPermissionGranted = shizukuGranted,
                daemonConnected = daemonAlive
            )
        }
    }

    /**
     * Dispatches a mapped action for a physical button KeyEvent (ACTION_DOWN / ACTION_UP).
     * Returns true if the original gamepad KeyEvent should be swallowed.
     */
    fun dispatchMappedAction(
        context: Context,
        action: MappedAction,
        keyAction: Int,
        repeatCount: Int,
        targetDisplayId: Int = Display.DEFAULT_DISPLAY
    ): Boolean {
        return when (action.kind) {
            ActionKind.BLOCK -> true

            ActionKind.MEDIA_KEY -> {
                if (repeatCount == 0 && (keyAction == KeyEvent.ACTION_DOWN || keyAction == KeyEvent.ACTION_UP)) {
                    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val now = SystemClock.uptimeMillis()
                    audio.dispatchMediaKeyEvent(KeyEvent(now, now, keyAction, action.keyCode, 0))
                }
                true
            }

            ActionKind.VOLUME -> {
                if (keyAction == KeyEvent.ACTION_DOWN) {
                    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    when (action.systemId) {
                        "vol_up" -> audio.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_RAISE,
                            AudioManager.FLAG_SHOW_UI
                        )
                        "vol_down" -> audio.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_LOWER,
                            AudioManager.FLAG_SHOW_UI
                        )
                        "vol_mute" -> audio.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_TOGGLE_MUTE,
                            AudioManager.FLAG_SHOW_UI
                        )
                    }
                }
                true
            }

            ActionKind.SYSTEM_ACTION -> {
                if (keyAction == KeyEvent.ACTION_DOWN && repeatCount == 0) {
                    executeSystemAction(context, action.systemId)
                }
                true
            }

            ActionKind.KEY_EVENT -> {
                ioExecutor.execute {
                    val injected = injectKeyViaShizuku(keyAction, action.keyCode, action.metaState, repeatCount, targetDisplayId)
                        || injectKeyViaDaemon(keyAction, action.keyCode, action.metaState, repeatCount, targetDisplayId)
                    if (!injected) {
                        refreshStatus()
                    }
                }
                true
            }

            ActionKind.SCROLL -> {
                if (keyAction == KeyEvent.ACTION_DOWN) {
                    val delta = action.keyCode.toFloat().takeIf { it != 0f } ?: 2f
                    val isHorizontal = action.systemId == "h"
                    val vScroll = if (isHorizontal) 0f else delta
                    val hScroll = if (isHorizontal) delta else 0f
                    val (cx, cy) = getDisplayCenter(context, targetDisplayId)
                    ioExecutor.execute {
                        val injected = injectScrollViaShizuku(vScroll, hScroll, cx, cy, targetDisplayId)
                            || injectScrollViaDaemon(vScroll, hScroll, cx, cy, targetDisplayId)
                        if (!injected) {
                            refreshStatus()
                        }
                    }
                }
                true
            }
        }
    }

    private fun executeSystemAction(context: Context, systemId: String) {
        val service = ThorDeckAccessibilityService.instance
        when (systemId) {
            "back" -> service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            "recents" -> service?.triggerRecents()
            "open_termux" -> DeckActions.openTermuxOnTopScreen(context)
            "shot_top" -> {
                val targets = ScreenshotManager.resolveDisplayTargets(context)
                ScreenshotManager.captureDisplay(context, targets.topDisplayId, "D${targets.topDisplayId}") {}
            }
            "shot_bot" -> {
                val targets = ScreenshotManager.resolveDisplayTargets(context)
                ScreenshotManager.captureDisplay(context, targets.bottomDisplayId, "D${targets.bottomDisplayId}") {}
            }
        }
    }

    private fun injectKeyViaShizuku(
        action: Int,
        keyCode: Int,
        metaState: Int,
        repeatCount: Int,
        displayId: Int
    ): Boolean {
        return runCatching {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return false

            var im = shizukuInputManager
            var method = shizukuInjectMethod
            if (im == null || method == null) {
                val rawBinder = SystemServiceHelper.getSystemService("input") ?: return false
                val wrapped = ShizukuBinderWrapper(rawBinder)
                val stubClass = Class.forName("android.hardware.input.IInputManager\$Stub")
                val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                im = asInterface.invoke(null, wrapped) ?: return false
                method = im.javaClass.getMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType
                )
                shizukuInputManager = im
                shizukuInjectMethod = method
            }

            val now = SystemClock.uptimeMillis()
            val keyEvent = KeyEvent(
                now,
                now,
                action,
                keyCode,
                repeatCount,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD
            )
            if (displayId >= 0) {
                runCatching { setDisplayIdMethod?.invoke(keyEvent, displayId) }
            }
            val result = method.invoke(im, keyEvent, 0)
            result !is Boolean || result
        }.getOrElse {
            shizukuInputManager = null
            shizukuInjectMethod = null
            false
        }
    }

    private fun getDisplayCenter(context: Context, displayId: Int): Pair<Float, Float> {
        return runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = dm.getDisplay(displayId) ?: dm.getDisplay(Display.DEFAULT_DISPLAY)
            val mode = display?.mode
            if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                val rot = display.rotation
                val rotated = rot == android.view.Surface.ROTATION_90 || rot == android.view.Surface.ROTATION_270
                val w = if (rotated) mode.physicalHeight else mode.physicalWidth
                val h = if (rotated) mode.physicalWidth else mode.physicalHeight
                (w / 2f) to (h / 2f)
            } else {
                960f to 540f
            }
        }.getOrDefault(960f to 540f)
    }

    private fun injectScrollViaShizuku(
        vScroll: Float,
        hScroll: Float,
        x: Float,
        y: Float,
        displayId: Int
    ): Boolean {
        var event: MotionEvent? = null
        return try {
            if (!Shizuku.pingBinder()) return false
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return false

            var im = shizukuInputManager
            var method = shizukuInjectMethod
            if (im == null || method == null) {
                val rawBinder = SystemServiceHelper.getSystemService("input") ?: return false
                val wrapped = ShizukuBinderWrapper(rawBinder)
                val stubClass = Class.forName("android.hardware.input.IInputManager\$Stub")
                val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                im = asInterface.invoke(null, wrapped) ?: return false
                method = im.javaClass.getMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType
                )
                shizukuInputManager = im
                shizukuInjectMethod = method
            }

            val now = SystemClock.uptimeMillis()
            val props = arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_MOUSE
                }
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
                    setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
                }
            )
            event = MotionEvent.obtain(
                now,
                now,
                MotionEvent.ACTION_SCROLL,
                1,
                props,
                coords,
                0,
                0,
                1.0f,
                1.0f,
                0,
                0,
                InputDevice.SOURCE_MOUSE,
                0
            )
            if (displayId >= 0) {
                runCatching { setMotionDisplayIdMethod?.invoke(event, displayId) }
            }
            val result = method.invoke(im, event, 0)
            result !is Boolean || result
        } catch (_: Throwable) {
            shizukuInputManager = null
            shizukuInjectMethod = null
            false
        } finally {
            event?.recycle()
        }
    }

    private fun injectScrollViaDaemon(
        vScroll: Float,
        hScroll: Float,
        x: Float,
        y: Float,
        displayId: Int
    ): Boolean {
        val cmd = if (hScroll != 0f) {
            "SCROLL2 $vScroll $hScroll $x $y $displayId"
        } else {
            "SCROLL $vScroll $x $y $displayId"
        }
        repeat(2) {
            if (ensureDaemonConnection()) {
                val reply = runCatching {
                    daemonOut?.println(cmd)
                    daemonIn?.readLine()
                }.getOrNull()
                if (reply == "OK") return true
                closeDaemonConnection()
            }
        }
        return false
    }

    private fun injectKeyViaDaemon(
        action: Int,
        keyCode: Int,
        metaState: Int,
        repeatCount: Int,
        displayId: Int
    ): Boolean {
        val cmd = "KEY $action $keyCode $metaState $repeatCount $displayId"
        repeat(2) {
            if (ensureDaemonConnection()) {
                val reply = runCatching {
                    daemonOut?.println(cmd)
                    daemonIn?.readLine()
                }.getOrNull()
                if (reply == "OK") return true
                closeDaemonConnection()
            }
        }
        return false
    }

    private fun pingDaemon(): Boolean {
        if (ensureDaemonConnection()) {
            val reply = runCatching {
                daemonOut?.println("PING")
                daemonIn?.readLine()
            }.getOrNull()
            if (reply == "PONG") return true
            closeDaemonConnection()
        }
        return false
    }

    private fun ensureDaemonConnection(): Boolean {
        val existing = daemonSocket
        if (existing != null && existing.isConnected && !existing.isClosed) {
            return true
        }
        closeDaemonConnection()
        return runCatching {
            val socket = Socket()
            socket.connect(InetSocketAddress("127.0.0.1", ThorInputDaemon.PORT), 350)
            socket.tcpNoDelay = true
            socket.soTimeout = 500
            daemonSocket = socket
            daemonOut = PrintWriter(OutputStreamWriter(socket.getOutputStream()), true)
            daemonIn = BufferedReader(InputStreamReader(socket.getInputStream()))
            true
        }.getOrDefault(false)
    }

    private fun closeDaemonConnection() {
        runCatching { daemonOut?.close() }
        runCatching { daemonIn?.close() }
        runCatching { daemonSocket?.close() }
        daemonOut = null
        daemonIn = null
        daemonSocket = null
    }

    fun getTermuxStartDaemonCommand(): String {
        return "APK=\$(adb shell pm path com.thordeck.app | tr -d '\\r' | sed 's/package://') && adb shell \"CLASSPATH=\$APK nohup app_process /system/bin com.thordeck.app.daemon.ThorInputDaemon >/dev/null 2>&1 &\""
    }
}
