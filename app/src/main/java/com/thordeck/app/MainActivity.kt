package com.thordeck.app

import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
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
        displayTargets = ScreenshotManager.resolveDisplayTargets(this)
        mdnsDiscovery.start()
        KeyInjectionEngine.refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        mdnsDiscovery.syncNow()
        KeyInjectionEngine.refreshStatus()
    }

    override fun onStop() {
        mdnsDiscovery.stop()
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        mdnsDiscovery.shutdown()
        super.onDestroy()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
