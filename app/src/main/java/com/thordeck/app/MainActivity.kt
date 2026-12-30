package com.thordeck.app

import android.app.ActivityOptions
import android.app.Dialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.thordeck.app.data.AdbDiscoveryStatus
import com.thordeck.app.data.AdbMdnsDiscovery
import com.thordeck.app.data.BootAutoLauncher
import com.thordeck.app.data.DeckActions
import com.thordeck.app.data.DisplayTargets
import com.thordeck.app.data.ScreenshotManager
import com.thordeck.app.gamepad.GamepadProfileStore
import com.thordeck.app.gamepad.InstalledAppInfo
import com.thordeck.app.gamepad.KeyInjectionEngine
import com.thordeck.app.service.ThorDeckAccessibilityService
import com.thordeck.app.ui.ThorDeckScreen
import com.thordeck.app.ui.theme.ThorDeckTheme

class MainActivity : ComponentActivity() {

    private lateinit var mdnsDiscovery: AdbMdnsDiscovery
    private val mainHandler = Handler(Looper.getMainLooper())
    private var displayTargets by mutableStateOf(DisplayTargets(0, 1))
    private var autoLaunchOnBoot by mutableStateOf(true)
    private var isCapturingTop by mutableStateOf(false)
    private var isCapturingBottom by mutableStateOf(false)
    private var isRefreshingAdb by mutableStateOf(false)
    private var installedApps by mutableStateOf<List<InstalledAppInfo>>(emptyList())
    private var isActivityStarted = false
    private var unlockReceiverRegistered = false
    private var lastImeResyncAtMs = 0L

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_USER_PRESENT -> scheduleSecondaryImeTargetResync(delayMs = 420L)
                Intent.ACTION_SCREEN_ON -> scheduleSecondaryImeTargetResync(delayMs = 650L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        GamepadProfileStore.ensureLoaded(this)
        KeyInjectionEngine.init()

        mdnsDiscovery = AdbMdnsDiscovery(this)
        displayTargets = ScreenshotManager.resolveDisplayTargets(this)
        autoLaunchOnBoot = BootAutoLauncher.isAutoLaunchEnabled(this)
        BootAutoLauncher.markCurrentBootHandled(this)
        registerUnlockReceiver()

        setContent {
            val adbState by mdnsDiscovery.state.collectAsState()
            val accessibilityEnabled by ThorDeckAccessibilityService.isEnabled.collectAsState()
            val gamepadConfig by GamepadProfileStore.state.collectAsState()
            val activeTopPackage by ThorDeckAccessibilityService.activeTopAppPackage.collectAsState()
            val lastPressedButton by ThorDeckAccessibilityService.lastPressedButton.collectAsState()
            val injectorStatus by KeyInjectionEngine.status.collectAsState()

            ThorDeckTheme {
                ThorDeckScreen(
                    adbState = adbState,
                    accessibilityEnabled = accessibilityEnabled,
                    autoLaunchOnBoot = autoLaunchOnBoot,
                    displayTargets = displayTargets,
                    isCapturingTop = isCapturingTop,
                    isCapturingBottom = isCapturingBottom,
                    isRefreshingAdb = isRefreshingAdb,
                    gamepadConfig = gamepadConfig,
                    activeTopPackage = activeTopPackage,
                    lastPressedButton = lastPressedButton,
                    injectorStatus = injectorStatus,
                    installedApps = installedApps,
                    onRefreshAdb = {
                        displayTargets = ScreenshotManager.resolveDisplayTargets(this@MainActivity)
                        isRefreshingAdb = true
                        mdnsDiscovery.refresh()
                        mainHandler.postDelayed({
                            isRefreshingAdb = false
                            val latest = mdnsDiscovery.state.value
                            val msg = when {
                                latest.status == AdbDiscoveryStatus.ACTIVE && latest.port != null ->
                                    "Wireless ADB: ${latest.ipAddress}:${latest.port}"
                                latest.status == AdbDiscoveryStatus.DISABLED ->
                                    "Wireless Debugging is OFF in Settings"
                                else -> latest.detail
                            }
                            toast(msg)
                        }, 450L)
                    },
                    onToggleAutoBoot = {
                        autoLaunchOnBoot = !autoLaunchOnBoot
                        BootAutoLauncher.setAutoLaunchEnabled(this@MainActivity, autoLaunchOnBoot)
                        toast(
                            if (autoLaunchOnBoot) "Auto-launch on Screen-2 at boot: ON"
                            else "Auto-launch on boot: OFF"
                        )
                    },
                    onCopyAdbEndpoint = { ip, port ->
                        val cmd = "adb connect 127.0.0.1:$port"
                        DeckActions.copyToClipboard(this@MainActivity, "ADB Connect", cmd)
                        toast("Copied: $cmd ($ip:$port)")
                    },
                    onOpenTermux = {
                        DeckActions.openTermuxOnTopScreen(this@MainActivity).onFailure { err ->
                            toast(err.message ?: "Unable to launch Termux")
                        }
                    },
                    onTriggerRecents = {
                        val service = ThorDeckAccessibilityService.instance
                        if (service != null) {
                            if (!service.triggerRecents()) {
                                toast("Unable to open Recents")
                            }
                        } else {
                            toast("Enable Thor Deck in Accessibility Settings")
                            DeckActions.openAccessibilitySettings(this@MainActivity)
                        }
                    },
                    onShotTop = {
                        if (isCapturingTop) return@ThorDeckScreen
                        val targetId = displayTargets.topDisplayId
                        isCapturingTop = true
                        ScreenshotManager.captureDisplay(
                            context = this@MainActivity,
                            displayId = targetId,
                            displayTag = "D$targetId"
                        ) { res ->
                            isCapturingTop = false
                            res.onSuccess {
                                toast("Saved Top (D$targetId) screenshot")
                            }.onFailure { err ->
                                toast(err.message ?: "Failed to capture D$targetId")
                                if (ThorDeckAccessibilityService.instance == null) {
                                    DeckActions.openAccessibilitySettings(this@MainActivity)
                                }
                            }
                        }
                    },
                    onShotBottom = {
                        if (isCapturingBottom) return@ThorDeckScreen
                        displayTargets = ScreenshotManager.resolveDisplayTargets(this@MainActivity)
                        val targetId = displayTargets.bottomDisplayId
                        isCapturingBottom = true
                        ScreenshotManager.captureDisplay(
                            context = this@MainActivity,
                            displayId = targetId,
                            displayTag = "D$targetId"
                        ) { res ->
                            isCapturingBottom = false
                            res.onSuccess {
                                toast("Saved Bottom (D$targetId) screenshot")
                            }.onFailure { err ->
                                toast(err.message ?: "Failed to capture D$targetId")
                                if (ThorDeckAccessibilityService.instance == null) {
                                    DeckActions.openAccessibilitySettings(this@MainActivity)
                                }
                            }
                        }
                    },
                    onOpenWirelessDebugging = {
                        DeckActions.openWirelessDebuggingSettings(this@MainActivity).onFailure {
                            toast("Enable Developer Options in Android Settings first")
                        }
                    },
                    onOpenAccessibilitySettings = {
                        DeckActions.openAccessibilitySettings(this@MainActivity).onFailure {
                            toast("Unable to open Accessibility Settings")
                        }
                    },
                    onToggleGamepadMaster = {
                        val next = !gamepadConfig.masterEnabled
                        GamepadProfileStore.setMasterEnabled(this@MainActivity, next)
                        toast(if (next) "Gamepad Mapper: ON" else "Gamepad Mapper: OFF")
                    },
                    onToggleProfileEnabled = { pkg, enabled ->
                        GamepadProfileStore.setProfileEnabled(this@MainActivity, pkg, enabled)
                        toast(if (enabled) "Profile enabled" else "Profile paused")
                    },
                    onMapButton = { pkg, button, action ->
                        GamepadProfileStore.setButtonMapping(this@MainActivity, pkg, button, action)
                        toast(
                            if (action == null) "${button.shortLabel} unmapped"
                            else "${button.shortLabel} → ${action.label}"
                        )
                    },
                    onAddProfile = { pkg, label ->
                        GamepadProfileStore.addOrUpdateProfile(this@MainActivity, pkg, label)
                        toast("Profile ready: $label")
                    },
                    onDeleteProfile = { pkg ->
                        GamepadProfileStore.deleteProfile(this@MainActivity, pkg)
                        toast("Profile removed")
                    },
                    onLoadInstalledApps = {
                        installedApps = GamepadProfileStore.queryLaunchableApps(this@MainActivity)
                    },
                    onRequestShizuku = {
                        val ok = KeyInjectionEngine.requestShizukuPermission()
                        if (!ok) toast("Start Shizuku first via Wireless Debugging")
                    },
                    onCopyDaemonCommand = {
                        DeckActions.copyToClipboard(this@MainActivity, "Thor Pad Daemon", "thor-pad-daemon")
                        toast("Copied 'thor-pad-daemon' — run it in Termux")
                    },
                    onRefreshInjector = {
                        KeyInjectionEngine.refreshStatus()
                    },
                    onExitDeck = {
                        finishAndRemoveTask()
                    }
                )
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        displayTargets = ScreenshotManager.resolveDisplayTargets(this)
    }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
        displayTargets = ScreenshotManager.resolveDisplayTargets(this)
        mdnsDiscovery.start()
        KeyInjectionEngine.refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        mdnsDiscovery.syncNow()
        KeyInjectionEngine.refreshStatus()
        scheduleSecondaryImeTargetResync(delayMs = 350L)
    }

    override fun onStop() {
        isActivityStarted = false
        mdnsDiscovery.stop()
        super.onStop()
    }

    override fun onDestroy() {
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(unlockReceiver) }
            unlockReceiverRegistered = false
        }
        mainHandler.removeCallbacksAndMessages(null)
        mdnsDiscovery.shutdown()
        super.onDestroy()
    }

    private fun registerUnlockReceiver() {
        if (unlockReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        // CRITICAL: ACTION_USER_PRESENT is broadcast by com.android.systemui (uid != system_server),
        // so Android 13/14 drops it with BroadcastQueue Exported Denial unless RECEIVER_EXPORTED is set.
        ContextCompat.registerReceiver(
            this,
            unlockReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        unlockReceiverRegistered = true
    }

    /**
     * AYN Thor firmware quirk: dismissing SecondaryKeyguard4 (or launching onto Display 4
     * while Display 0 holds focus) leaves Display 4's imeControlTarget on SecondaryDisplayLauncher
     * while imeLayeringTarget is ThorDeck, causing Gboard showInsets() calls to miss ThorDeck.
     * Perform a brief zero-dim focus pulse on Display 4 so WindowManager runs
     * updateInputMethodTargetWindow(displayId=4) and re-syncs imeControlTarget to ThorDeck.
     */
    private fun scheduleSecondaryImeTargetResync(delayMs: Long = 420L) {
        val currentDisplayId = display?.displayId ?: Display.DEFAULT_DISPLAY
        if (currentDisplayId == Display.DEFAULT_DISPLAY) return
        mainHandler.postDelayed({
            if (!isActivityStarted || isFinishing || isDestroyed) return@postDelayed
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) return@postDelayed
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastImeResyncAtMs < 2_000L) return@postDelayed
            lastImeResyncAtMs = now
            performSecondaryImeTargetResync(currentDisplayId)
        }, delayMs)
    }

    private fun performSecondaryImeTargetResync(displayId: Int) {
        runCatching {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
            val selfIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(selfIntent, opts)
        }
        runCatching {
            val pulse = Dialog(this).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                window?.apply {
                    setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    setLayout(1, 1)
                    setWindowAnimations(0)
                }
            }
            pulse.show()
            mainHandler.postDelayed({
                runCatching { if (pulse.isShowing) pulse.dismiss() }
            }, 80L)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
