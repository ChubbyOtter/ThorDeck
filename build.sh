#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$PROJECT_DIR"

export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
GRADLE_BIN="${GRADLE_BIN:-$HOME/tools/gradle-8.11.1/bin/gradle}"
APP_PKG="com.thordeck.app"
MAIN_ACTIVITY=".MainActivity"
APK_OUT="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"

INSTALL=false
TARGET_DISPLAY=""
if [ "${1:-}" = "install" ]; then
    INSTALL=true
    shift
    if [ "${1:-}" = "--display" ] && [ -n "${2:-}" ]; then
        TARGET_DISPLAY="$2"
        shift 2
    fi
fi

"$GRADLE_BIN" assembleDebug "$@"

echo "Built APK: $APK_OUT"

if [ "$INSTALL" = true ]; then
    echo "Installing via adb..."
    adb install -r "$APK_OUT"
    if [ -n "$TARGET_DISPLAY" ]; then
        echo "Launching $APP_PKG/$MAIN_ACTIVITY on display $TARGET_DISPLAY..."
        adb shell am start --display "$TARGET_DISPLAY" -n "$APP_PKG/$MAIN_ACTIVITY"
    else
        echo "Launching $APP_PKG/$MAIN_ACTIVITY..."
        adb shell am start -n "$APP_PKG/$MAIN_ACTIVITY"
    fi
fi
