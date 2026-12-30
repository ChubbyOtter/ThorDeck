package com.thordeck.app.gamepad

import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import com.thordeck.app.ui.theme.OledColors

/**
 * Physical digital buttons on the AYN Thor's Odin Controller
 * (verified from /system/usr/keylayout/Vendor_2020_Product_0111.kl).
 */
enum class GamepadButton(
    val keyCode: Int,
    val label: String,
    val shortLabel: String,
    val accent: Color,
    val isAnalogStick: Boolean = false
) {
    A(KeyEvent.KEYCODE_BUTTON_A, "A Button", "A", OledColors.RetroRed),
    B(KeyEvent.KEYCODE_BUTTON_B, "B Button", "B", OledColors.RetroYellow),
    X(KeyEvent.KEYCODE_BUTTON_X, "X Button", "X", OledColors.RetroBlue),
    Y(KeyEvent.KEYCODE_BUTTON_Y, "Y Button", "Y", OledColors.RetroGreen),

    L1(KeyEvent.KEYCODE_BUTTON_L1, "L1 Bumper", "L1", OledColors.RetroSilver),
    R1(KeyEvent.KEYCODE_BUTTON_R1, "R1 Bumper", "R1", OledColors.RetroSilver),
    L2(KeyEvent.KEYCODE_BUTTON_L2, "L2 Trigger", "L2", OledColors.RetroSilver),
    R2(KeyEvent.KEYCODE_BUTTON_R2, "R2 Trigger", "R2", OledColors.RetroSilver),

    DPAD_UP(KeyEvent.KEYCODE_DPAD_UP, "D-Pad Up", "▲", OledColors.RetroSilver),
    DPAD_DOWN(KeyEvent.KEYCODE_DPAD_DOWN, "D-Pad Down", "▼", OledColors.RetroSilver),
    DPAD_LEFT(KeyEvent.KEYCODE_DPAD_LEFT, "D-Pad Left", "◄", OledColors.RetroSilver),
    DPAD_RIGHT(KeyEvent.KEYCODE_DPAD_RIGHT, "D-Pad Right", "►", OledColors.RetroSilver),

    SELECT(KeyEvent.KEYCODE_BUTTON_SELECT, "Select", "SEL", OledColors.RetroSilver),
    START(KeyEvent.KEYCODE_BUTTON_START, "Start", "STA", OledColors.RetroSilver),
    L3(KeyEvent.KEYCODE_BUTTON_THUMBL, "L3 Click", "L3", OledColors.RetroBlue),
    R3(KeyEvent.KEYCODE_BUTTON_THUMBR, "R3 Click", "R3", OledColors.RetroGreen),

    LS_UP(-101, "Left Stick Up", "L▲", OledColors.RetroBlue, isAnalogStick = true),
    LS_DOWN(-102, "Left Stick Down", "L▼", OledColors.RetroBlue, isAnalogStick = true),
    LS_LEFT(-103, "Left Stick Left", "L◄", OledColors.RetroBlue, isAnalogStick = true),
    LS_RIGHT(-104, "Left Stick Right", "L►", OledColors.RetroBlue, isAnalogStick = true),

    RS_UP(-105, "Right Stick Up", "R▲", OledColors.RetroGreen, isAnalogStick = true),
    RS_DOWN(-106, "Right Stick Down", "R▼", OledColors.RetroGreen, isAnalogStick = true),
    RS_LEFT(-107, "Right Stick Left", "R◄", OledColors.RetroGreen, isAnalogStick = true),
    RS_RIGHT(-108, "Right Stick Right", "R►", OledColors.RetroGreen, isAnalogStick = true);

    companion object {
        private val byKeyCode = entries.filter { !it.isAnalogStick }.associateBy { it.keyCode }
        fun fromKeyCode(keyCode: Int): GamepadButton? = if (keyCode > 0) byKeyCode[keyCode] else null
    }
}

enum class ActionKind {
    KEY_EVENT,      // Requires Shizuku or Local ADB Daemon (keeps Gboard untouched)
    SCROLL,         // Mouse-wheel AXIS_VSCROLL on Display 0 via Shizuku or Local ADB Daemon
    MEDIA_KEY,      // Native AudioManager.dispatchMediaKeyEvent (zero helper needed)
    VOLUME,         // Native AudioManager.adjustStreamVolume (zero helper needed)
    SYSTEM_ACTION,  // Native AccessibilityService / DeckActions (zero helper needed)
    BLOCK           // Swallow button press without injecting anything
}

enum class ActionCategory(val title: String) {
    TERMINAL("Terminal & Keys"),
    NAVIGATION("Arrows & Page"),
    MEDIA("Media & Volume"),
    SYSTEM("System & Deck")
}

data class MappedAction(
    val id: String,
    val label: String,
    val shortLabel: String,
    val kind: ActionKind,
    val category: ActionCategory,
    val keyCode: Int = 0,
    val metaState: Int = 0,
    val systemId: String = ""
) {
    val requiresPrivilegedInjector: Boolean
        get() = kind == ActionKind.KEY_EVENT || kind == ActionKind.SCROLL
}

object ActionPresets {
    private const val CTRL_META = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON

    // Terminal & Keyboard keys
    val ENTER = MappedAction("key_enter", "Enter", "Enter", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_ENTER)
    val BACKSPACE = MappedAction("key_del", "Backspace", "Bksp", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_DEL)
    val SLASH = MappedAction("key_slash", "Slash (/)", "/", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_SLASH)
    val TAB = MappedAction("key_tab", "Tab", "Tab", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_TAB)
    val ESC = MappedAction("key_esc", "Escape", "Esc", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_ESCAPE)
    val SPACE = MappedAction("key_space", "Space", "Space", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_SPACE)
    val FORWARD_DEL = MappedAction("key_fdel", "Forward Del", "Del", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_FORWARD_DEL)
    val CTRL_C = MappedAction("key_ctrl_c", "Ctrl + C", "^C", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_C, CTRL_META)
    val CTRL_D = MappedAction("key_ctrl_d", "Ctrl + D", "^D", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_D, CTRL_META)
    val CTRL_Z = MappedAction("key_ctrl_z", "Ctrl + Z", "^Z", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_Z, CTRL_META)
    val CTRL_Y = MappedAction("key_ctrl_y", "Ctrl + Y (Redo)", "^Y", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_Y, CTRL_META)
    val CTRL_L = MappedAction("key_ctrl_l", "Ctrl + L (Clear)", "^L", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_L, CTRL_META)
    val CTRL_A = MappedAction("key_ctrl_a", "Ctrl + A (Start)", "^A", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_A, CTRL_META)
    val CTRL_E = MappedAction("key_ctrl_e", "Ctrl + E (End)", "^E", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_E, CTRL_META)
    val KEY_J = MappedAction("key_j", "Key J (YT -10s)", "J -10s", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_J)
    val KEY_K = MappedAction("key_k", "Key K (YT Play)", "K Play", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_K)
    val KEY_L = MappedAction("key_l", "Key L (YT +10s)", "L +10s", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_L)
    val KEY_F = MappedAction("key_f", "Key F (Fullscreen)", "F Full", ActionKind.KEY_EVENT, ActionCategory.TERMINAL, KeyEvent.KEYCODE_F)

    // Arrows, Scroll & Page navigation
    val SCROLL_UP = MappedAction("scroll_up", "Scroll Up", "Scr↑", ActionKind.SCROLL, ActionCategory.NAVIGATION, keyCode = 2, systemId = "v")
    val SCROLL_DOWN = MappedAction("scroll_down", "Scroll Down", "Scr↓", ActionKind.SCROLL, ActionCategory.NAVIGATION, keyCode = -2, systemId = "v")
    val SCROLL_LEFT = MappedAction("scroll_left", "Scroll Left", "Scr←", ActionKind.SCROLL, ActionCategory.NAVIGATION, keyCode = -2, systemId = "h")
    val SCROLL_RIGHT = MappedAction("scroll_right", "Scroll Right", "Scr→", ActionKind.SCROLL, ActionCategory.NAVIGATION, keyCode = 2, systemId = "h")
    val ARROW_UP = MappedAction("key_up", "Arrow Up", "↑", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_DPAD_UP)
    val ARROW_DOWN = MappedAction("key_down", "Arrow Down", "↓", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_DPAD_DOWN)
    val ARROW_LEFT = MappedAction("key_left", "Arrow Left", "←", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_DPAD_LEFT)
    val ARROW_RIGHT = MappedAction("key_right", "Arrow Right", "→", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_DPAD_RIGHT)
    val PAGE_UP = MappedAction("key_pgup", "Page Up", "PgUp", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_PAGE_UP)
    val PAGE_DOWN = MappedAction("key_pgdn", "Page Down", "PgDn", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_PAGE_DOWN)
    val MOVE_HOME = MappedAction("key_home_line", "Line Home", "Home", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_MOVE_HOME)
    val MOVE_END = MappedAction("key_end_line", "Line End", "End", ActionKind.KEY_EVENT, ActionCategory.NAVIGATION, KeyEvent.KEYCODE_MOVE_END)

    // Media & Volume (Native AudioManager — works without Shizuku/ADB)
    val MEDIA_PLAY_PAUSE = MappedAction("media_play_pause", "Play / Pause", "Play", ActionKind.MEDIA_KEY, ActionCategory.MEDIA, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    val MEDIA_NEXT = MappedAction("media_next", "Next Track", "Next", ActionKind.MEDIA_KEY, ActionCategory.MEDIA, KeyEvent.KEYCODE_MEDIA_NEXT)
    val MEDIA_PREV = MappedAction("media_prev", "Previous", "Prev", ActionKind.MEDIA_KEY, ActionCategory.MEDIA, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    val MEDIA_REWIND = MappedAction("media_rew", "Rewind", "Rew", ActionKind.MEDIA_KEY, ActionCategory.MEDIA, KeyEvent.KEYCODE_MEDIA_REWIND)
    val MEDIA_FF = MappedAction("media_ff", "Fast Forward", "Fwd", ActionKind.MEDIA_KEY, ActionCategory.MEDIA, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
    val VOL_UP = MappedAction("vol_up", "Volume Up", "Vol+", ActionKind.VOLUME, ActionCategory.MEDIA, systemId = "vol_up")
    val VOL_DOWN = MappedAction("vol_down", "Volume Down", "Vol-", ActionKind.VOLUME, ActionCategory.MEDIA, systemId = "vol_down")
    val VOL_MUTE = MappedAction("vol_mute", "Mute Audio", "Mute", ActionKind.VOLUME, ActionCategory.MEDIA, systemId = "vol_mute")

    // System & Deck Actions (Native Accessibility — works without Shizuku/ADB)
    val SYS_BACK = MappedAction("sys_back", "Android Back", "Back", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "back")
    val SYS_HOME = MappedAction("sys_home", "Android Home", "Home", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "home")
    val SYS_RECENTS = MappedAction("sys_recents", "Recents", "Tasks", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "recents")
    val SYS_SHOT_TOP = MappedAction("sys_shot_top", "Shot Top (D0)", "Shot0", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "shot_top")
    val SYS_SHOT_BOT = MappedAction("sys_shot_bot", "Shot Bottom", "Shot1", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "shot_bot")
    val SYS_TERMUX = MappedAction("sys_termux", "Open Termux", "Termux", ActionKind.SYSTEM_ACTION, ActionCategory.SYSTEM, systemId = "open_termux")
    val BLOCK = MappedAction("block", "Block Button", "Block", ActionKind.BLOCK, ActionCategory.SYSTEM)

    val all: List<MappedAction> = listOf(
        ENTER, BACKSPACE, SLASH, TAB, ESC, SPACE, FORWARD_DEL,
        CTRL_C, CTRL_D, CTRL_Z, CTRL_Y, CTRL_L, CTRL_A, CTRL_E,
        KEY_J, KEY_K, KEY_L, KEY_F,
        SCROLL_UP, SCROLL_DOWN, SCROLL_LEFT, SCROLL_RIGHT,
        ARROW_UP, ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT,
        PAGE_UP, PAGE_DOWN, MOVE_HOME, MOVE_END,
        MEDIA_PLAY_PAUSE, MEDIA_NEXT, MEDIA_PREV, MEDIA_REWIND, MEDIA_FF,
        VOL_UP, VOL_DOWN, VOL_MUTE,
        SYS_BACK, SYS_HOME, SYS_RECENTS, SYS_SHOT_TOP, SYS_SHOT_BOT, SYS_TERMUX,
        BLOCK
    )

    private val byId = all.associateBy { it.id }

    fun fromId(id: String): MappedAction? = byId[id]
}

data class AppProfile(
    val packageName: String,
    val appLabel: String,
    val enabled: Boolean = true,
    val mappings: Map<GamepadButton, MappedAction> = emptyMap()
) {
    val isGlobal: Boolean get() = packageName == GLOBAL_PACKAGE

    companion object {
        const val GLOBAL_PACKAGE = "*"
    }
}

enum class InjectionBackend(val label: String) {
    SHIZUKU("Shizuku"),
    ADB_DAEMON("ADB Helper"),
    NATIVE_ONLY("Native Only")
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)
