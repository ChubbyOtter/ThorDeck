# Thor Deck

A native Kotlin + Jetpack Compose (Material 3) secondary-screen control deck and per-app gamepad mapper built for the **AYN Thor** dual-screen Android handheld.

Styled in a true-black Dark OLED **Retro Rainbow × 3DS** colorway to maximize OLED lifespan and fit the bottom 3.92" secondary screen (`1240×1080`, `538×444 dp` landscape) without ever stealing keyboard/IME focus.

## Features

### Deck Tab (3×2 Secondary-Screen Control Grid)
- **Live Wireless Debugging IP:Port Banner** — Combines `Settings.Global` (`adb_wifi_enabled`), `service.adb.tls.port`, `NsdManager` (`_adb-tls-connect._tcp.`), `ContentObserver`, and Wi-Fi `NetworkCallback` so the live Wireless ADB port stays accurate across Wi-Fi switches and app resumes. Tap when OFF to jump straight into Developer Options.
- **Open Termux** — Launches `com.termux` explicitly onto Display 0 (Top Screen) via `ActivityOptions.setLaunchDisplayId(0)`.
- **Recents** — Triggers the Android task switcher via `AccessibilityService.GLOBAL_ACTION_RECENTS`.
- **Exit Deck** — Cleanly closes Thor Deck (`finishAndRemoveTask()`) when opening dual-screen apps or games.
- **Shot Top (D0) & Shot Bottom (D1)** — Captures either physical display via `AccessibilityService.takeScreenshot(displayId, ...)` (with shell `screencap` fallback) and saves PNGs into `Pictures/Screenshots` via `MediaStore`.
- **Once-Per-Boot Auto-Launch** — Optional `Boot` toggle in the header (`BootCompletedReceiver` + `BootAutoLauncher`) automatically opens Thor Deck onto the secondary display after reboot.

### Pad Tab (Per-App Gamepad & Analog Stick Mapper)
- **Dual-Screen Aware** — `ThorDeckAccessibilityService` inspects `windowsOnAllDisplays` for Display 0 (Top Screen), so interacting with Thor Deck on Screen-2 never overrides your active Top-Screen app profile.
- **Visual `Buttons | Sticks` Mapper** — 100% tap-driven Retro Rainbow ABXY diamond, D-Pad, shoulders/triggers, and Left/Right analog stick clusters with live button-press highlight and a 2-tap categorized action picker (zero `TextField`s).
- **Starter Presets + `+ App` Picker**:
  - **Termux**: `A → Enter`, `B → Backspace`, `X → /`, `Y → Esc`, `L1 → Ctrl+C`, `R1 → Space`, `L2/R2 → Page Up/Down`, `Right Stick Up/Down → Terminal Scroll Up/Down`.
  - **YouTube**: `A → Play/Pause`, `B → Back`, `L1/R1 → J/L (-10s/+10s)`, `X/Y → Vol-/Vol+`.
  - **Global** fallback profile + add any installed app.
- **Dual Key/Scroll Injection Engine (Zero IME Impact)**:
  - Native `AudioManager` & Accessibility actions for Media, Volume, Back/Home/Recents, and Screenshots (no helper required).
  - **Shizuku** (`IInputManager` binder wrapper) OR built-in loopback **`ThorInputDaemon`** (`127.0.0.1:47621`) for full keyboard (`KeyEvent`), mouse-wheel scroll (`AXIS_VSCROLL`), and passive evdev analog stick watching on `Odin Controller` (never uses `EVIOCGRAB`, so games keep native stick input).

### Dual-Screen IME Safe Architecture
- Zero `TextField`, `BasicTextField`, or auto-focusable input views anywhere in the UI.
- Uses `android:windowSoftInputMode="stateUnspecified|adjustNothing"` + `systemBarsPadding()` so Gboard pops up cleanly over Screen-2 when typing in Top-Screen apps.
- Declares `android:configChanges="density|screenSize|smallestScreenSize|..."` on `MainActivity` so Display 4's sleep/wake density toggle (`369dpi ↔ 320dpi`) never recreates the Activity window and orphans AYN Thor's `ImeInsetsSourceProvider` control target.
- Listens for `ACTION_USER_PRESENT` (unlock) and runs a brief zero-dim 1px focus pulse on Display 4 once `SecondaryKeyguard4` exits, preventing AYN Thor's `computeImeControlTarget()` from leaving `mImeControlTarget` stuck on `SecondaryDisplayLauncher`.

## Build & Install

### Requirements
- Android SDK (`compileSdk = 35`, `minSdk = 30`, `targetSdk = 34`)
- JDK 17+

> **Desktop / Android Studio note:** [gradle.properties](gradle.properties) includes `android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2` for on-device ARM64 Termux builds. Comment out that line when building on macOS, Linux x86_64, or Windows.

### Build APK
```bash
./gradlew assembleDebug
```

### Install & Launch on Secondary Screen (AYN Thor)
Find your secondary display ID (`adb shell dumpsys display | grep mDisplayId`, typically `4` on AYN Thor):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start --display 4 -n com.thordeck.app/.MainActivity
```

On-device in Termux, you can also use the included build script:
```bash
./build.sh install --display 4
```

### Starting the Gamepad Injection Helper (Optional, No Root)
For keyboard, terminal scroll, and analog stick injection without Shizuku, start the loopback ADB helper once per reboot:

```bash
./scripts/thor-pad-daemon
```

Then enable **Thor Deck Controls** under **Android Settings → Accessibility**.

## Project Structure
- `app/src/main/java/com/thordeck/app/ui/` — Compose UI (`ThorDeckScreen.kt`, `GamepadMapperPane.kt`, `theme/ThorDeckTheme.kt`)
- `app/src/main/java/com/thordeck/app/gamepad/` — Profiles, presets, and `KeyInjectionEngine.kt` (Shizuku + loopback daemon)
- `app/src/main/java/com/thordeck/app/daemon/ThorInputDaemon.java` — Loopback `app_process` key/scroll injector & passive `Odin Controller` evdev reader
- `app/src/main/java/com/thordeck/app/service/` — `ThorDeckAccessibilityService.kt` & `BootCompletedReceiver.kt`
- `app/src/main/java/com/thordeck/app/data/` — `AdbMdnsDiscovery.kt`, `ScreenshotManager.kt`, `DeckActions.kt`, `BootAutoLauncher.kt`
- `scripts/thor-pad-daemon` — One-command launcher for `ThorInputDaemon`
