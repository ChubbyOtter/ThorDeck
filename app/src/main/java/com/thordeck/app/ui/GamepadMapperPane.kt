package com.thordeck.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.thordeck.app.gamepad.ActionCategory
import com.thordeck.app.gamepad.ActionPresets
import com.thordeck.app.gamepad.AppProfile
import com.thordeck.app.gamepad.GamepadButton
import com.thordeck.app.gamepad.GamepadConfigState
import com.thordeck.app.gamepad.InjectionBackend
import com.thordeck.app.gamepad.InjectorStatus
import com.thordeck.app.gamepad.InstalledAppInfo
import com.thordeck.app.gamepad.MappedAction
import com.thordeck.app.ui.theme.OledColors

/**
 * Visual per-app controller mapper tailored for the AYN Thor's Retro Rainbow 3DS layout.
 * Strictly zero TextFields/IME inputs — 100% tap-driven cards, chips, and dialogs.
 */
@Composable
fun GamepadMapperPane(
    config: GamepadConfigState,
    activeTopPackage: String?,
    lastPressedButton: GamepadButton?,
    injectorStatus: InjectorStatus,
    installedApps: List<InstalledAppInfo>,
    compact: Boolean,
    onToggleMaster: () -> Unit,
    onToggleProfileEnabled: (String, Boolean) -> Unit,
    onMapButton: (String, GamepadButton, MappedAction?) -> Unit,
    onAddProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onLoadInstalledApps: () -> Unit,
    onRequestShizuku: () -> Unit,
    onCopyDaemonCommand: () -> Unit,
    onRefreshInjector: () -> Unit,
    modifier: Modifier = Modifier
) {
    val defaultPkg = remember(config.profiles, activeTopPackage) {
        config.profiles.firstOrNull { it.packageName == activeTopPackage }?.packageName
            ?: config.profiles.firstOrNull()?.packageName
            ?: "com.termux"
    }
    var selectedPkg by remember { mutableStateOf(defaultPkg) }
    val selectedProfile = config.profiles.firstOrNull { it.packageName == selectedPkg }
        ?: config.profiles.firstOrNull()

    var editingButton by remember { mutableStateOf<GamepadButton?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showInjectorDialog by remember { mutableStateOf(false) }
    var showSticksView by remember { mutableStateOf(false) }

    val gap = if (compact) 7.dp else 10.dp

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        // 1. Profile Tabs + Engine Status Strip
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = OledColors.BarSurface,
            border = BorderStroke(1.dp, OledColors.TileBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Scrollable app profile chips
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        config.profiles.forEach { profile ->
                            val isSelected = profile.packageName == selectedProfile?.packageName
                            val isLiveTop = profile.packageName == activeTopPackage
                            val accent = when {
                                isLiveTop -> OledColors.RetroGreen
                                isSelected -> OledColors.RetroBlue
                                else -> OledColors.TextSecondary
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSelected) accent.copy(alpha = 0.2f) else OledColors.TileSurface,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) accent.copy(alpha = 0.75f) else OledColors.TileBorder
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { selectedPkg = profile.packageName }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isLiveTop) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(OledColors.RetroGreen)
                                        )
                                    }
                                    Text(
                                        text = profile.appLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                                        ),
                                        color = if (isSelected) OledColors.TextPrimary else OledColors.TextSecondary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${profile.mappings.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = accent
                                    )
                                }
                            }
                        }

                        // + Add App Profile chip
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = OledColors.TileSurface,
                            border = BorderStroke(1.dp, OledColors.TileBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    onLoadInstalledApps()
                                    showAppPicker = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add app profile",
                                    tint = OledColors.RetroYellow,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "App",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = OledColors.RetroYellow
                                )
                            }
                        }
                    }

                    // Key Injector Status Pill (Shizuku / ADB Helper / Setup)
                    val engineReady = injectorStatus.activeBackend != InjectionBackend.NATIVE_ONLY
                    val engineColor = if (engineReady) OledColors.RetroGreen else OledColors.RetroYellow
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = engineColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, engineColor.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                onRefreshInjector()
                                showInjectorDialog = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (engineReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = "Injector status",
                                tint = engineColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (engineReady) injectorStatus.activeBackend.label else "Keys Setup",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = engineColor,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Selected profile controls row
                if (selectedProfile != null) {
                    val stickCount = selectedProfile.mappings.keys.count { it.isAnalogStick }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Buttons / Sticks visual sub-switcher
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = OledColors.TileSurface,
                            border = BorderStroke(0.75.dp, OledColors.TileBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (!showSticksView) OledColors.RetroBlue.copy(alpha = 0.24f) else Color.Transparent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { showSticksView = false }
                                ) {
                                    Text(
                                        text = "Buttons",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (!showSticksView) FontWeight.ExtraBold else FontWeight.SemiBold
                                        ),
                                        color = if (!showSticksView) OledColors.TextPrimary else OledColors.TextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (showSticksView) OledColors.RetroGreen.copy(alpha = 0.24f) else Color.Transparent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { showSticksView = true }
                                ) {
                                    Text(
                                        text = if (stickCount > 0) "Sticks ($stickCount)" else "Sticks",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (showSticksView) FontWeight.ExtraBold else FontWeight.SemiBold
                                        ),
                                        color = if (showSticksView) OledColors.RetroGreen else OledColors.TextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (selectedProfile.isGlobal) {
                                "Global fallback"
                            } else {
                                selectedProfile.packageName
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = OledColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        // Master Pad ON/OFF chip
                        val masterColor = if (config.masterEnabled) OledColors.RetroGreen else OledColors.RetroRed
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = masterColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, masterColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onToggleMaster)
                        ) {
                            Text(
                                text = if (config.masterEnabled) "Pad ON" else "Pad OFF",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = masterColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        // Profile enable/disable chip
                        val profColor = if (selectedProfile.enabled) OledColors.RetroBlue else OledColors.TextSecondary
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = profColor.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, profColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    onToggleProfileEnabled(selectedProfile.packageName, !selectedProfile.enabled)
                                }
                        ) {
                            Text(
                                text = if (selectedProfile.enabled) "Active" else "Paused",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = profColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        if (!selectedProfile.isGlobal) {
                            Surface(
                                shape = CircleShape,
                                color = OledColors.TileSurface,
                                border = BorderStroke(0.75.dp, OledColors.TileBorder),
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val pkgToDelete = selectedProfile.packageName
                                        onDeleteProfile(pkgToDelete)
                                        selectedPkg = config.profiles
                                            .firstOrNull { it.packageName != pkgToDelete }
                                            ?.packageName ?: AppProfile.GLOBAL_PACKAGE
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete profile",
                                        tint = OledColors.RetroRed,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Visual 3DS / Odin Controller Layout (Buttons or Analog Sticks)
        if (selectedProfile != null) {
            val mappings = selectedProfile.mappings
            if (showSticksView) {
                AnalogSticksPane(
                    mappings = mappings,
                    lastPressedButton = lastPressedButton,
                    daemonConnected = injectorStatus.daemonConnected,
                    gap = gap,
                    onSelectButton = { editingButton = it },
                    onOpenInjectorSetup = {
                        onRefreshInjector()
                        showInjectorDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                // Top Row: L1 / L2 / R2 / R1 shoulders & triggers
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 46.dp else 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    listOf(
                        GamepadButton.L1,
                        GamepadButton.L2,
                        GamepadButton.R2,
                        GamepadButton.R1
                    ).forEach { btn ->
                        ControllerButtonCard(
                            button = btn,
                            action = mappings[btn],
                            highlighted = lastPressedButton == btn,
                            compact = true,
                            onClick = { editingButton = btn },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }

                // Main Body: D-Pad (left) | Select/Start/L3/R3 (center) | Retro Rainbow ABXY Diamond (right)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    // Left: D-Pad cross
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OledColors.BarSurface,
                        border = BorderStroke(1.dp, OledColors.TileBorder),
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Spacer(modifier = Modifier.weight(0.45f))
                                ControllerButtonCard(
                                    button = GamepadButton.DPAD_UP,
                                    action = mappings[GamepadButton.DPAD_UP],
                                    highlighted = lastPressedButton == GamepadButton.DPAD_UP,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.DPAD_UP },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                Spacer(modifier = Modifier.weight(0.45f))
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ControllerButtonCard(
                                    button = GamepadButton.DPAD_LEFT,
                                    action = mappings[GamepadButton.DPAD_LEFT],
                                    highlighted = lastPressedButton == GamepadButton.DPAD_LEFT,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.DPAD_LEFT },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                ControllerButtonCard(
                                    button = GamepadButton.DPAD_RIGHT,
                                    action = mappings[GamepadButton.DPAD_RIGHT],
                                    highlighted = lastPressedButton == GamepadButton.DPAD_RIGHT,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.DPAD_RIGHT },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Spacer(modifier = Modifier.weight(0.45f))
                                ControllerButtonCard(
                                    button = GamepadButton.DPAD_DOWN,
                                    action = mappings[GamepadButton.DPAD_DOWN],
                                    highlighted = lastPressedButton == GamepadButton.DPAD_DOWN,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.DPAD_DOWN },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                Spacer(modifier = Modifier.weight(0.45f))
                            }
                        }
                    }

                    // Center: Select / Start / L3 / R3
                    Column(
                        modifier = Modifier
                            .weight(0.85f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ControllerButtonCard(
                                button = GamepadButton.SELECT,
                                action = mappings[GamepadButton.SELECT],
                                highlighted = lastPressedButton == GamepadButton.SELECT,
                                compact = true,
                                onClick = { editingButton = GamepadButton.SELECT },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            ControllerButtonCard(
                                button = GamepadButton.START,
                                action = mappings[GamepadButton.START],
                                highlighted = lastPressedButton == GamepadButton.START,
                                compact = true,
                                onClick = { editingButton = GamepadButton.START },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ControllerButtonCard(
                                button = GamepadButton.L3,
                                action = mappings[GamepadButton.L3],
                                highlighted = lastPressedButton == GamepadButton.L3,
                                compact = true,
                                onClick = { editingButton = GamepadButton.L3 },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            ControllerButtonCard(
                                button = GamepadButton.R3,
                                action = mappings[GamepadButton.R3],
                                highlighted = lastPressedButton == GamepadButton.R3,
                                compact = true,
                                onClick = { editingButton = GamepadButton.R3 },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }

                    // Right: Retro Rainbow 3DS ABXY Diamond (X top, Y left, A right, B bottom)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OledColors.BarSurface,
                        border = BorderStroke(1.dp, OledColors.TileBorder),
                        modifier = Modifier
                            .weight(1.25f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Top: X (Blue)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Spacer(modifier = Modifier.weight(0.45f))
                                ControllerButtonCard(
                                    button = GamepadButton.X,
                                    action = mappings[GamepadButton.X],
                                    highlighted = lastPressedButton == GamepadButton.X,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.X },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                Spacer(modifier = Modifier.weight(0.45f))
                            }
                            // Middle: Y (Green) & A (Red)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ControllerButtonCard(
                                    button = GamepadButton.Y,
                                    action = mappings[GamepadButton.Y],
                                    highlighted = lastPressedButton == GamepadButton.Y,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.Y },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                ControllerButtonCard(
                                    button = GamepadButton.A,
                                    action = mappings[GamepadButton.A],
                                    highlighted = lastPressedButton == GamepadButton.A,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.A },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                            // Bottom: B (Yellow)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Spacer(modifier = Modifier.weight(0.45f))
                                ControllerButtonCard(
                                    button = GamepadButton.B,
                                    action = mappings[GamepadButton.B],
                                    highlighted = lastPressedButton == GamepadButton.B,
                                    compact = true,
                                    onClick = { editingButton = GamepadButton.B },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                                Spacer(modifier = Modifier.weight(0.45f))
                            }
                        }
                    }
                }
            }
            }
        }
    }

    // Action Picker Dialog (2-tap remapping — zero TextFields)
    val targetButton = editingButton
    if (targetButton != null && selectedProfile != null) {
        ActionPickerDialog(
            button = targetButton,
            profileLabel = selectedProfile.appLabel,
            currentAction = selectedProfile.mappings[targetButton],
            onSelect = { action ->
                onMapButton(selectedProfile.packageName, targetButton, action)
                editingButton = null
            },
            onDismiss = { editingButton = null }
        )
    }

    // App Picker Dialog (zero TextFields)
    if (showAppPicker) {
        AppPickerDialog(
            apps = installedApps,
            existingPackages = config.profiles.map { it.packageName }.toSet(),
            onPickApp = { app ->
                onAddProfile(app.packageName, app.label)
                selectedPkg = app.packageName
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false }
        )
    }

    // Key Injection Backend Status / Setup Dialog
    if (showInjectorDialog) {
        InjectorSetupDialog(
            status = injectorStatus,
            onRequestShizuku = onRequestShizuku,
            onCopyDaemonCommand = onCopyDaemonCommand,
            onRefresh = onRefreshInjector,
            onDismiss = { showInjectorDialog = false }
        )
    }
}

@Composable
private fun AnalogSticksPane(
    mappings: Map<GamepadButton, MappedAction>,
    lastPressedButton: GamepadButton?,
    daemonConnected: Boolean,
    gap: androidx.compose.ui.unit.Dp,
    onSelectButton: (GamepadButton) -> Unit,
    onOpenInjectorSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (!daemonConnected) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OledColors.RetroYellow.copy(alpha = 0.13f),
                border = BorderStroke(1.dp, OledColors.RetroYellow.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenInjectorSetup)
            ) {
                Text(
                    text = "Analog stick tilts use ADB Helper (run 'thor-pad-daemon' in Termux) · Tap for setup",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = OledColors.RetroYellow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            StickClusterCard(
                title = "LEFT STICK",
                accent = OledColors.RetroBlue,
                up = GamepadButton.LS_UP,
                down = GamepadButton.LS_DOWN,
                left = GamepadButton.LS_LEFT,
                right = GamepadButton.LS_RIGHT,
                center = GamepadButton.L3,
                mappings = mappings,
                lastPressedButton = lastPressedButton,
                onSelectButton = onSelectButton,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            StickClusterCard(
                title = "RIGHT STICK",
                accent = OledColors.RetroGreen,
                up = GamepadButton.RS_UP,
                down = GamepadButton.RS_DOWN,
                left = GamepadButton.RS_LEFT,
                right = GamepadButton.RS_RIGHT,
                center = GamepadButton.R3,
                mappings = mappings,
                lastPressedButton = lastPressedButton,
                onSelectButton = onSelectButton,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun StickClusterCard(
    title: String,
    accent: Color,
    up: GamepadButton,
    down: GamepadButton,
    left: GamepadButton,
    right: GamepadButton,
    center: GamepadButton,
    mappings: Map<GamepadButton, MappedAction>,
    lastPressedButton: GamepadButton?,
    onSelectButton: (GamepadButton) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OledColors.BarSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    fontSize = 10.sp
                ),
                color = accent
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Spacer(modifier = Modifier.weight(0.6f))
                ControllerButtonCard(
                    button = up,
                    action = mappings[up],
                    highlighted = lastPressedButton == up,
                    compact = true,
                    onClick = { onSelectButton(up) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Spacer(modifier = Modifier.weight(0.6f))
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ControllerButtonCard(
                    button = left,
                    action = mappings[left],
                    highlighted = lastPressedButton == left,
                    compact = true,
                    onClick = { onSelectButton(left) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                ControllerButtonCard(
                    button = center,
                    action = mappings[center],
                    highlighted = lastPressedButton == center,
                    compact = true,
                    onClick = { onSelectButton(center) },
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                )
                ControllerButtonCard(
                    button = right,
                    action = mappings[right],
                    highlighted = lastPressedButton == right,
                    compact = true,
                    onClick = { onSelectButton(right) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Spacer(modifier = Modifier.weight(0.6f))
                ControllerButtonCard(
                    button = down,
                    action = mappings[down],
                    highlighted = lastPressedButton == down,
                    compact = true,
                    onClick = { onSelectButton(down) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Spacer(modifier = Modifier.weight(0.6f))
            }
        }
    }
}

@Composable
private fun ControllerButtonCard(
    button: GamepadButton,
    action: MappedAction?,
    highlighted: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMapped = action != null
    val borderColor = when {
        highlighted -> OledColors.TextPrimary
        isMapped -> button.accent.copy(alpha = 0.8f)
        else -> OledColors.TileBorder
    }
    val bgColor = when {
        highlighted -> button.accent.copy(alpha = 0.35f)
        isMapped -> button.accent.copy(alpha = 0.14f)
        else -> OledColors.TileSurface
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(if (highlighted || isMapped) 1.25.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = button.shortLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (compact) 11.sp else 12.sp
                ),
                color = if (isMapped) button.accent else OledColors.TextSecondary,
                maxLines = 1
            )
            Text(
                text = action?.shortLabel ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isMapped) FontWeight.Bold else FontWeight.Normal,
                    fontSize = if (compact) 10.sp else 11.sp
                ),
                color = if (isMapped) OledColors.TextPrimary else OledColors.TextSecondary.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionPickerDialog(
    button: GamepadButton,
    profileLabel: String,
    currentAction: MappedAction?,
    onSelect: (MappedAction?) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = OledColors.BarSurface,
            border = BorderStroke(1.dp, button.accent.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = button.accent.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, button.accent)
                        ) {
                            Text(
                                text = button.shortLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = button.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Map ${button.label}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = OledColors.TextPrimary
                            )
                            Text(
                                text = "Profile: $profileLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = OledColors.TextSecondary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (currentAction != null) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = OledColors.RetroRed.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, OledColors.RetroRed.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onSelect(null) }
                            ) {
                                Text(
                                    text = "Unmap",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = OledColors.RetroRed,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = OledColors.TileSurface,
                            border = BorderStroke(1.dp, OledColors.TileBorder),
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close",
                                    tint = OledColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ActionCategory.entries.forEach { category ->
                        val items = ActionPresets.all.filter { it.category == category }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = category.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                ),
                                color = OledColors.TextSecondary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items.forEach { preset ->
                                    val selected = currentAction?.id == preset.id
                                    val chipAccent = if (selected) OledColors.RetroGreen else OledColors.TileBorder
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) OledColors.RetroGreen.copy(alpha = 0.22f) else OledColors.TileSurface,
                                        border = BorderStroke(1.dp, chipAccent),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelect(preset) }
                                    ) {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                            ),
                                            color = if (selected) OledColors.RetroGreen else OledColors.TextPrimary,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<InstalledAppInfo>,
    existingPackages: Set<String>,
    onPickApp: (InstalledAppInfo) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = OledColors.BarSurface,
            border = BorderStroke(1.dp, OledColors.RetroYellow.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .fillMaxHeight(0.85f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Add App Profile",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = OledColors.TextPrimary
                    )
                    Surface(
                        shape = CircleShape,
                        color = OledColors.TileSurface,
                        border = BorderStroke(1.dp, OledColors.TileBorder),
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = OledColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(apps, key = { it.packageName }) { app ->
                        val alreadyAdded = app.packageName in existingPackages
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = OledColors.TileSurface,
                            border = BorderStroke(
                                1.dp,
                                if (alreadyAdded) OledColors.RetroGreen.copy(alpha = 0.45f) else OledColors.TileBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onPickApp(app) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = OledColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OledColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (alreadyAdded) {
                                    Text(
                                        text = "Open",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = OledColors.RetroGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InjectorSetupDialog(
    status: InjectorStatus,
    onRequestShizuku: () -> Unit,
    onCopyDaemonCommand: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = OledColors.BarSurface,
            border = BorderStroke(1.dp, OledColors.TileBorder),
            modifier = Modifier
                .fillMaxWidth(0.90f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Key Injection Engine",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = OledColors.TextPrimary
                    )
                    Surface(
                        shape = CircleShape,
                        color = OledColors.TileSurface,
                        border = BorderStroke(1.dp, OledColors.TileBorder),
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = OledColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Text(
                    text = "Media, Volume, Back & Recents always work natively. For keyboard keys (Enter, Backspace, Ctrl+C in Termux) without touching Gboard, use Shizuku OR the Termux ADB Helper:",
                    style = MaterialTheme.typography.bodySmall,
                    color = OledColors.TextSecondary
                )

                // Shizuku row
                val shizukuColor = when {
                    status.shizukuPermissionGranted -> OledColors.RetroGreen
                    status.shizukuRunning -> OledColors.RetroYellow
                    else -> OledColors.TextSecondary
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OledColors.TileSurface,
                    border = BorderStroke(1.dp, shizukuColor.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "1. Shizuku",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = OledColors.TextPrimary
                            )
                            Text(
                                text = when {
                                    status.shizukuPermissionGranted -> "Connected & authorized"
                                    status.shizukuRunning -> "Running — tap Grant"
                                    else -> "Not running (optional)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = shizukuColor
                            )
                        }
                        if (status.shizukuRunning && !status.shizukuPermissionGranted) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = OledColors.RetroBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onRequestShizuku)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Security,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Grant",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                        color = Color.Black
                                    )
                                }
                            }
                        }
                    }
                }

                // Termux ADB Helper row
                val daemonColor = if (status.daemonConnected) OledColors.RetroGreen else OledColors.RetroYellow
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OledColors.TileSurface,
                    border = BorderStroke(1.dp, daemonColor.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "2. Termux ADB Helper",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = OledColors.TextPrimary
                            )
                            Text(
                                text = if (status.daemonConnected) {
                                    "Connected on 127.0.0.1:47621"
                                } else {
                                    "Run 'thor-pad-daemon' in Termux"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = daemonColor
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = OledColors.RetroGreen.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, OledColors.RetroGreen.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onCopyDaemonCommand)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = OledColors.RetroGreen,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Copy Cmd",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = OledColors.RetroGreen
                                )
                            }
                        }
                    }
                }

                // Re-check status button
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OledColors.TileSurface,
                    border = BorderStroke(1.dp, OledColors.TileBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onRefresh)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = OledColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Re-check Connection",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = OledColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}
