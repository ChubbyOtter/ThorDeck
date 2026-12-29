package com.thordeck.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thordeck.app.data.AdbDiscoveryStatus
import com.thordeck.app.data.AdbEndpointState
import com.thordeck.app.data.DisplayTargets
import com.thordeck.app.gamepad.GamepadButton
import com.thordeck.app.gamepad.GamepadConfigState
import com.thordeck.app.gamepad.GamepadProfileStore
import com.thordeck.app.gamepad.InjectionBackend
import com.thordeck.app.gamepad.InjectorStatus
import com.thordeck.app.gamepad.InstalledAppInfo
import com.thordeck.app.gamepad.MappedAction
import com.thordeck.app.ui.theme.OledColors

private enum class DeckTab {
    DECK,
    PAD
}

/**
 * Dual-mode Dark OLED Retro Rainbow Control Deck & Per-App Gamepad Mapper for the AYN Thor.
 * Strictly read-only Text + clickable Buttons/Cards (ZERO TextFields or focusable inputs)
 * so Gboard / soft IME can appear freely over Screen-2 without losing focus.
 */
@Composable
fun ThorDeckScreen(
    adbState: AdbEndpointState,
    accessibilityEnabled: Boolean,
    autoLaunchOnBoot: Boolean,
    displayTargets: DisplayTargets,
    isCapturingTop: Boolean,
    isCapturingBottom: Boolean,
    isRefreshingAdb: Boolean,
    gamepadConfig: GamepadConfigState,
    activeTopPackage: String?,
    lastPressedButton: GamepadButton?,
    injectorStatus: InjectorStatus,
    installedApps: List<InstalledAppInfo>,
    onRefreshAdb: () -> Unit,
    onToggleAutoBoot: () -> Unit,
    onCopyAdbEndpoint: (String, Int) -> Unit,
    onOpenTermux: () -> Unit,
    onTriggerRecents: () -> Unit,
    onShotTop: () -> Unit,
    onShotBottom: () -> Unit,
    onOpenWirelessDebugging: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleGamepadMaster: () -> Unit,
    onToggleProfileEnabled: (String, Boolean) -> Unit,
    onMapButton: (String, GamepadButton, MappedAction?) -> Unit,
    onAddProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onLoadInstalledApps: () -> Unit,
    onRequestShizuku: () -> Unit,
    onCopyDaemonCommand: () -> Unit,
    onRefreshInjector: () -> Unit,
    onExitDeck: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var activeTab by remember { mutableStateOf(DeckTab.DECK) }

    fun tap(action: () -> Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        action()
    }

    val activeProfile = remember(gamepadConfig, activeTopPackage) {
        GamepadProfileStore.resolveProfileForPackage(activeTopPackage)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OledColors.TrueBlack)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxHeight < 500.dp
        val gap = if (compact) 8.dp else 13.dp
        val outerPad = if (compact) 9.dp else 16.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 920.dp)
                .padding(outerPad),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            // 0. Compact Mode Switcher + Live Active Profile Badge + Boot Toggle
            DeckHeaderBar(
                activeTab = activeTab,
                activeProfileLabel = activeProfile?.appLabel,
                activeProfileMappingCount = activeProfile?.mappings?.size ?: 0,
                masterPadEnabled = gamepadConfig.masterEnabled,
                injectorReady = injectorStatus.activeBackend != InjectionBackend.NATIVE_ONLY,
                autoLaunchOnBoot = autoLaunchOnBoot,
                onSelectTab = { tab ->
                    tap {
                        activeTab = tab
                        if (tab == DeckTab.PAD) onRefreshInjector()
                    }
                },
                onToggleMasterPad = { tap(onToggleGamepadMaster) },
                onToggleAutoBoot = { tap(onToggleAutoBoot) },
                onExitDeck = { tap(onExitDeck) }
            )

            // Accessibility Prompt Strip (only visible until enabled)
            if (!accessibilityEnabled) {
                AccessibilityPromptBar(
                    compact = compact,
                    onEnableClick = { tap(onOpenAccessibilitySettings) }
                )
            }

            if (activeTab == DeckTab.DECK) {
                // 1. Live Wireless Debugging Status Deck
                WirelessAdbCard(
                    state = adbState,
                    isRefreshing = isRefreshingAdb,
                    compact = compact,
                    onRefresh = { tap(onRefreshAdb) },
                    onCopy = { ip, port -> tap { onCopyAdbEndpoint(ip, port) } },
                    onOpenWirelessDebugging = { tap(onOpenWirelessDebugging) }
                )

                // 2. 3DS-Inspired Dark OLED Tactile Button Deck
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        DeckActionTile(
                            title = "Open Termux",
                            subtitle = "Top Screen (D${displayTargets.topDisplayId})",
                            badge = "TOP · D0",
                            icon = Icons.Rounded.Terminal,
                            accent = OledColors.RetroGreen,
                            compact = compact,
                            onClick = { tap(onOpenTermux) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )

                        DeckActionTile(
                            title = "Recents",
                            subtitle = if (accessibilityEnabled) "Task Switcher" else "Needs Accessibility",
                            badge = "TASKS",
                            icon = Icons.Rounded.Layers,
                            accent = OledColors.RetroBlue,
                            compact = compact,
                            onClick = { tap(onTriggerRecents) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        DeckActionTile(
                            title = if (isCapturingTop) "Saving..." else "Shot Top (D0)",
                            subtitle = "Gallery PNG",
                            badge = "D${displayTargets.topDisplayId}",
                            icon = Icons.Rounded.ScreenshotMonitor,
                            accent = OledColors.RetroYellow,
                            compact = compact,
                            enabled = !isCapturingTop,
                            onClick = { tap(onShotTop) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )

                        val bottomSubtitle = if (displayTargets.bottomDisplayId == 1) {
                            "Gallery PNG"
                        } else {
                            "Display ${displayTargets.bottomDisplayId} PNG"
                        }
                        DeckActionTile(
                            title = if (isCapturingBottom) "Saving..." else "Shot Bottom (D1)",
                            subtitle = bottomSubtitle,
                            badge = "D${displayTargets.bottomDisplayId}",
                            icon = Icons.Rounded.CameraAlt,
                            accent = OledColors.RetroRed,
                            compact = compact,
                            enabled = !isCapturingBottom,
                            onClick = { tap(onShotBottom) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )

                        DeckActionTile(
                            title = "Wireless ADB",
                            subtitle = "Dev Settings",
                            badge = "DEV",
                            icon = Icons.Rounded.DeveloperMode,
                            accent = OledColors.RetroSilver,
                            compact = compact,
                            onClick = { tap(onOpenWirelessDebugging) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            } else {
                GamepadMapperPane(
                    config = gamepadConfig,
                    activeTopPackage = activeTopPackage,
                    lastPressedButton = lastPressedButton,
                    injectorStatus = injectorStatus,
                    installedApps = installedApps,
                    compact = compact,
                    onToggleMaster = { tap(onToggleGamepadMaster) },
                    onToggleProfileEnabled = { pkg, en -> tap { onToggleProfileEnabled(pkg, en) } },
                    onMapButton = { pkg, btn, act -> tap { onMapButton(pkg, btn, act) } },
                    onAddProfile = { pkg, lbl -> tap { onAddProfile(pkg, lbl) } },
                    onDeleteProfile = { pkg -> tap { onDeleteProfile(pkg) } },
                    onLoadInstalledApps = onLoadInstalledApps,
                    onRequestShizuku = { tap(onRequestShizuku) },
                    onCopyDaemonCommand = { tap(onCopyDaemonCommand) },
                    onRefreshInjector = { tap(onRefreshInjector) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DeckHeaderBar(
    activeTab: DeckTab,
    activeProfileLabel: String?,
    activeProfileMappingCount: Int,
    masterPadEnabled: Boolean,
    injectorReady: Boolean,
    autoLaunchOnBoot: Boolean,
    onSelectTab: (DeckTab) -> Unit,
    onToggleMasterPad: () -> Unit,
    onToggleAutoBoot: () -> Unit,
    onExitDeck: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 4-dot Retro Rainbow emblem + Deck / Pad segmented switch
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = OledColors.BarSurface,
            border = BorderStroke(1.dp, OledColors.TileBorder)
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                ModePill(
                    label = "Deck",
                    selected = activeTab == DeckTab.DECK,
                    accent = OledColors.RetroBlue,
                    showDot = false,
                    onClick = { onSelectTab(DeckTab.DECK) }
                )
                ModePill(
                    label = "Pad",
                    selected = activeTab == DeckTab.PAD,
                    accent = OledColors.RetroGreen,
                    showDot = masterPadEnabled && activeProfileLabel != null,
                    onClick = { onSelectTab(DeckTab.PAD) }
                )
            }
        }

        // Live active Top-Screen Gamepad profile badge (tap to toggle ON/OFF)
        val badgeActive = masterPadEnabled && activeProfileLabel != null
        val badgeColor = when {
            !masterPadEnabled -> OledColors.RetroRed
            badgeActive && injectorReady -> OledColors.RetroGreen
            badgeActive -> OledColors.RetroYellow
            else -> OledColors.TextSecondary
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = badgeColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onToggleMasterPad)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SportsEsports,
                    contentDescription = "Gamepad profile",
                    tint = badgeColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = when {
                        !masterPadEnabled -> "Pad OFF"
                        activeProfileLabel != null -> "$activeProfileLabel ($activeProfileMappingCount)"
                        else -> "Pad Standby"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = badgeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Compact Boot toggle
        val bootColor = if (autoLaunchOnBoot) OledColors.RetroGreen else OledColors.TextSecondary
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (autoLaunchOnBoot) bootColor.copy(alpha = 0.14f) else OledColors.TileSurface,
            border = BorderStroke(
                1.dp,
                if (autoLaunchOnBoot) bootColor.copy(alpha = 0.5f) else OledColors.TileBorder
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onToggleAutoBoot)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = "Auto-launch on boot",
                    tint = bootColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (autoLaunchOnBoot) "Boot" else "Off",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = bootColor
                )
            }
        }

        // Compact Exit Deck button (frees Screen-2 for dual-screen apps/games)
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = OledColors.RetroRed.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, OledColors.RetroRed.copy(alpha = 0.55f)),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onExitDeck)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Exit Thor Deck",
                    tint = OledColors.RetroRed,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Exit",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = OledColors.RetroRed
                )
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    accent: Color,
    showDot: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.65f)) else null,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(OledColors.RetroGreen)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                ),
                color = if (selected) OledColors.TextPrimary else OledColors.TextSecondary
            )
        }
    }
}

@Composable
private fun WirelessAdbCard(
    state: AdbEndpointState,
    isRefreshing: Boolean,
    compact: Boolean,
    onRefresh: () -> Unit,
    onCopy: (String, Int) -> Unit,
    onOpenWirelessDebugging: () -> Unit
) {
    val effectiveStatus = if (isRefreshing) AdbDiscoveryStatus.SCANNING else state.status

    val statusColor = when (effectiveStatus) {
        AdbDiscoveryStatus.ACTIVE -> OledColors.RetroGreen
        AdbDiscoveryStatus.SCANNING -> OledColors.RetroYellow
        AdbDiscoveryStatus.DISABLED -> OledColors.TextSecondary
        AdbDiscoveryStatus.ERROR -> OledColors.RetroRed
    }

    val statusLabel = when (effectiveStatus) {
        AdbDiscoveryStatus.ACTIVE -> "ACTIVE"
        AdbDiscoveryStatus.SCANNING -> "CHECKING"
        AdbDiscoveryStatus.DISABLED -> "OFF"
        AdbDiscoveryStatus.ERROR -> "ERROR"
    }

    val isActiveWithPort = effectiveStatus == AdbDiscoveryStatus.ACTIVE &&
            !state.ipAddress.isNullOrBlank() && state.port != null

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = OledColors.BarSurface,
        border = BorderStroke(1.dp, OledColors.TileBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable {
                if (isActiveWithPort) {
                    onCopy(state.ipAddress!!, state.port!!)
                } else {
                    onOpenWirelessDebugging()
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Subtle 4-segment Super Famicom / New 3DS Retro Rainbow accent strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            ) {
                OledColors.RetroRainbow.forEach { stripeColor ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(stripeColor.copy(alpha = 0.85f))
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            OledColors.RetroRainbow.forEach { dotColor ->
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                        }
                        Text(
                            text = "WIRELESS ADB",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.9.sp
                            ),
                            color = OledColors.TextSecondary,
                            maxLines = 1
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = statusColor.copy(alpha = 0.16f),
                            border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (compact) 3.dp else 5.dp))

                    if (isActiveWithPort) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${state.ipAddress ?: "127.0.0.1"}:",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = if (compact) 19.sp else 23.sp
                                ),
                                color = OledColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.port.toString(),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = if (compact) 24.sp else 28.sp
                                ),
                                color = OledColors.RetroGreen,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy adb connect",
                                tint = OledColors.TextSecondary,
                                modifier = Modifier
                                    .padding(bottom = 3.dp, start = 2.dp)
                                    .size(15.dp)
                            )
                        }
                    } else {
                        Text(
                            text = if (effectiveStatus == AdbDiscoveryStatus.SCANNING) {
                                "Checking Wireless ADB..."
                            } else {
                                "Wireless ADB Off"
                            },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = if (compact) 18.sp else 22.sp
                            ),
                            color = if (effectiveStatus == AdbDiscoveryStatus.SCANNING) {
                                OledColors.RetroYellow
                            } else {
                                OledColors.TextSecondary
                            },
                            maxLines = 1
                        )
                        Text(
                            text = if (effectiveStatus == AdbDiscoveryStatus.DISABLED) {
                                "Tap here to enable in Developer Settings"
                            } else {
                                state.detail
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = OledColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isRefreshing) OledColors.RetroYellow.copy(alpha = 0.16f) else OledColors.TileSurface,
                    border = BorderStroke(
                        1.dp,
                        if (isRefreshing) OledColors.RetroYellow.copy(alpha = 0.6f) else OledColors.TileBorder
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = !isRefreshing, onClick = onRefresh)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Wireless Debugging port",
                            tint = if (isRefreshing) OledColors.RetroYellow else OledColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isRefreshing) "Checking" else "Refresh",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isRefreshing) OledColors.RetroYellow else OledColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessibilityPromptBar(
    compact: Boolean,
    onEnableClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OledColors.RetroYellow.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, OledColors.RetroYellow.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onEnableClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AccessibilityNew,
                contentDescription = null,
                tint = OledColors.RetroYellow,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Enable Thor Deck Accessibility for Pad, Recents & Shots",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = OledColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = OledColors.RetroYellow
            ) {
                Text(
                    text = "Enable",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = Color.Black,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun DeckActionTile(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accent: Color,
    compact: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = OledColors.TileSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) 0.44f else 0.18f)),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent)
                    )
                )
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = 0.15f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    ),
                    color = accent,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.18f),
                    border = BorderStroke(1.5.dp, accent.copy(alpha = 0.72f)),
                    modifier = Modifier.size(if (compact) 42.dp else 52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = accent,
                            modifier = Modifier.size(if (compact) 22.dp else 26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (compact) 6.dp else 9.dp))

                Text(
                    text = title,
                    style = (if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                        .copy(fontWeight = FontWeight.Bold),
                    color = OledColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(1.dp))

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = OledColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
