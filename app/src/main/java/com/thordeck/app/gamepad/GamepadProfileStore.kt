package com.thordeck.app.gamepad

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class GamepadConfigState(
    val masterEnabled: Boolean = true,
    val profiles: List<AppProfile> = emptyList()
)

object GamepadProfileStore {

    private const val PREFS_NAME = "thor_deck_gamepad_prefs"
    private const val KEY_MASTER_ENABLED = "master_enabled"
    private const val KEY_PROFILES_JSON = "profiles_json"
    private const val KEY_INITIALIZED = "profiles_initialized_v1"
    private const val KEY_MIGRATED_TERMUX_SCROLL = "migrated_termux_scroll_v2"
    private const val KEY_MIGRATED_TERMUX_SLASH = "migrated_termux_slash_v3"
    private const val KEY_MIGRATED_MINDTREE_PROFILE = "migrated_mindtree_profile_v4"
    private const val KEY_MIGRATED_MINDTREE_HSCROLL = "migrated_mindtree_hscroll_v5"

    private val _state = MutableStateFlow(GamepadConfigState())
    val state: StateFlow<GamepadConfigState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val masterEnabled = prefs.getBoolean(KEY_MASTER_ENABLED, true)
            val initialized = prefs.getBoolean(KEY_INITIALIZED, false)
            val profiles = if (!initialized) {
                val defaults = defaultProfiles()
                saveToPrefs(prefs, masterEnabled, defaults)
                prefs.edit()
                    .putBoolean(KEY_MIGRATED_TERMUX_SCROLL, true)
                    .putBoolean(KEY_MIGRATED_TERMUX_SLASH, true)
                    .putBoolean(KEY_MIGRATED_MINDTREE_PROFILE, true)
                    .putBoolean(KEY_MIGRATED_MINDTREE_HSCROLL, true)
                    .apply()
                defaults
            } else {
                var parsed = parseProfiles(prefs.getString(KEY_PROFILES_JSON, null))
                var changed = false
                if (!prefs.getBoolean(KEY_MIGRATED_TERMUX_SCROLL, false)) {
                    parsed = parsed.map { profile ->
                        if (profile.packageName == "com.termux") {
                            val nextMap = profile.mappings.toMutableMap()
                            nextMap.putIfAbsent(GamepadButton.RS_UP, ActionPresets.SCROLL_UP)
                            nextMap.putIfAbsent(GamepadButton.RS_DOWN, ActionPresets.SCROLL_DOWN)
                            profile.copy(mappings = nextMap)
                        } else {
                            profile
                        }
                    }
                    prefs.edit().putBoolean(KEY_MIGRATED_TERMUX_SCROLL, true).apply()
                    changed = true
                }
                if (!prefs.getBoolean(KEY_MIGRATED_TERMUX_SLASH, false)) {
                    parsed = parsed.map { profile ->
                        if (profile.packageName == "com.termux") {
                            val currentX = profile.mappings[GamepadButton.X]
                            if (currentX == null || currentX == ActionPresets.TAB) {
                                val nextMap = profile.mappings.toMutableMap()
                                nextMap[GamepadButton.X] = ActionPresets.SLASH
                                profile.copy(mappings = nextMap)
                            } else {
                                profile
                            }
                        } else {
                            profile
                        }
                    }
                    prefs.edit().putBoolean(KEY_MIGRATED_TERMUX_SLASH, true).apply()
                    changed = true
                }
                if (!prefs.getBoolean(KEY_MIGRATED_MINDTREE_PROFILE, false)) {
                    if (parsed.none { it.packageName == "com.mindtree.app" }) {
                        val mindTreeProfile = defaultMindTreeProfile()
                        val globalIdx = parsed.indexOfFirst { it.isGlobal }
                        parsed = if (globalIdx >= 0) {
                            parsed.toMutableList().apply { add(globalIdx, mindTreeProfile) }
                        } else {
                            parsed + mindTreeProfile
                        }
                        changed = true
                    }
                    prefs.edit().putBoolean(KEY_MIGRATED_MINDTREE_PROFILE, true).apply()
                }
                if (!prefs.getBoolean(KEY_MIGRATED_MINDTREE_HSCROLL, false)) {
                    parsed = parsed.map { profile ->
                        if (profile.packageName == "com.mindtree.app") {
                            val nextMap = profile.mappings.toMutableMap()
                            nextMap.putIfAbsent(GamepadButton.RS_LEFT, ActionPresets.SCROLL_LEFT)
                            nextMap.putIfAbsent(GamepadButton.RS_RIGHT, ActionPresets.SCROLL_RIGHT)
                            profile.copy(mappings = nextMap)
                        } else {
                            profile
                        }
                    }
                    prefs.edit().putBoolean(KEY_MIGRATED_MINDTREE_HSCROLL, true).apply()
                    changed = true
                }
                if (changed) {
                    saveToPrefs(prefs, masterEnabled, parsed)
                }
                parsed
            }
            _state.value = GamepadConfigState(
                masterEnabled = masterEnabled,
                profiles = profiles
            )
            loaded = true
        }
    }

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        val current = _state.value
        val updated = current.copy(masterEnabled = enabled)
        _state.value = updated
        persist(context, updated)
    }

    fun setProfileEnabled(context: Context, packageName: String, enabled: Boolean) {
        ensureLoaded(context)
        val updated = _state.value.copy(
            profiles = _state.value.profiles.map {
                if (it.packageName == packageName) it.copy(enabled = enabled) else it
            }
        )
        _state.value = updated
        persist(context, updated)
    }

    fun setButtonMapping(
        context: Context,
        packageName: String,
        button: GamepadButton,
        action: MappedAction?
    ) {
        ensureLoaded(context)
        val updated = _state.value.copy(
            profiles = _state.value.profiles.map { profile ->
                if (profile.packageName != packageName) {
                    profile
                } else {
                    val nextMap = profile.mappings.toMutableMap()
                    if (action == null) {
                        nextMap.remove(button)
                    } else {
                        nextMap[button] = action
                    }
                    profile.copy(mappings = nextMap)
                }
            }
        )
        _state.value = updated
        persist(context, updated)
    }

    fun addOrUpdateProfile(context: Context, packageName: String, appLabel: String): AppProfile {
        ensureLoaded(context)
        val existing = _state.value.profiles.firstOrNull { it.packageName == packageName }
        if (existing != null) return existing

        val newProfile = AppProfile(
            packageName = packageName,
            appLabel = appLabel,
            enabled = true,
            mappings = emptyMap()
        )
        val updated = _state.value.copy(
            profiles = _state.value.profiles + newProfile
        )
        _state.value = updated
        persist(context, updated)
        return newProfile
    }

    fun deleteProfile(context: Context, packageName: String) {
        ensureLoaded(context)
        val updated = _state.value.copy(
            profiles = _state.value.profiles.filterNot { it.packageName == packageName }
        )
        _state.value = updated
        persist(context, updated)
    }

    fun applyTermuxPreset(context: Context, packageName: String = "com.termux") {
        ensureLoaded(context)
        val termuxMap = defaultTermuxMappings()
        val exists = _state.value.profiles.any { it.packageName == packageName }
        val nextProfiles = if (exists) {
            _state.value.profiles.map {
                if (it.packageName == packageName) it.copy(enabled = true, mappings = termuxMap) else it
            }
        } else {
            _state.value.profiles + AppProfile(packageName, "Termux", true, termuxMap)
        }
        val updated = _state.value.copy(profiles = nextProfiles)
        _state.value = updated
        persist(context, updated)
    }

    fun resolveProfileForPackage(packageName: String?): AppProfile? {
        val current = _state.value
        if (!current.masterEnabled) return null
        if (!packageName.isNullOrBlank()) {
            val exact = current.profiles.firstOrNull { it.packageName == packageName }
            if (exact != null) {
                return if (exact.enabled && exact.mappings.isNotEmpty()) exact else null
            }
        }
        val global = current.profiles.firstOrNull { it.isGlobal }
        return if (global != null && global.enabled && global.mappings.isNotEmpty()) global else null
    }

    fun queryLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        val seen = linkedMapOf<String, String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName) continue
            if (pkg !in seen) {
                val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
                seen[pkg] = label
            }
        }
        return seen.entries
            .map { InstalledAppInfo(it.key, it.value) }
            .sortedBy { it.label.lowercase() }
    }

    private fun defaultProfiles(): List<AppProfile> = listOf(
        AppProfile(
            packageName = "com.termux",
            appLabel = "Termux",
            enabled = true,
            mappings = defaultTermuxMappings()
        ),
        AppProfile(
            packageName = "com.google.android.youtube",
            appLabel = "YouTube",
            enabled = true,
            mappings = mapOf(
                GamepadButton.A to ActionPresets.MEDIA_PLAY_PAUSE,
                GamepadButton.B to ActionPresets.SYS_BACK,
                GamepadButton.L1 to ActionPresets.KEY_J,
                GamepadButton.R1 to ActionPresets.KEY_L,
                GamepadButton.X to ActionPresets.VOL_DOWN,
                GamepadButton.Y to ActionPresets.VOL_UP
            )
        ),
        defaultMindTreeProfile(),
        AppProfile(
            packageName = AppProfile.GLOBAL_PACKAGE,
            appLabel = "Global",
            enabled = false,
            mappings = emptyMap()
        )
    )

    private fun defaultMindTreeProfile(): AppProfile = AppProfile(
        packageName = "com.mindtree.app",
        appLabel = "MindTree",
        enabled = true,
        mappings = mapOf(
            GamepadButton.A to ActionPresets.ENTER,
            GamepadButton.B to ActionPresets.ESC,
            GamepadButton.X to ActionPresets.TAB,
            GamepadButton.Y to ActionPresets.SPACE,
            GamepadButton.L1 to ActionPresets.CTRL_Z,
            GamepadButton.R1 to ActionPresets.CTRL_Y,
            GamepadButton.L2 to ActionPresets.PAGE_UP,
            GamepadButton.R2 to ActionPresets.PAGE_DOWN,
            GamepadButton.SELECT to ActionPresets.KEY_F,
            GamepadButton.START to ActionPresets.CTRL_L,
            GamepadButton.L3 to ActionPresets.FORWARD_DEL,
            GamepadButton.LS_UP to ActionPresets.ARROW_UP,
            GamepadButton.LS_DOWN to ActionPresets.ARROW_DOWN,
            GamepadButton.LS_LEFT to ActionPresets.ARROW_LEFT,
            GamepadButton.LS_RIGHT to ActionPresets.ARROW_RIGHT,
            GamepadButton.RS_UP to ActionPresets.SCROLL_UP,
            GamepadButton.RS_DOWN to ActionPresets.SCROLL_DOWN,
            GamepadButton.RS_LEFT to ActionPresets.SCROLL_LEFT,
            GamepadButton.RS_RIGHT to ActionPresets.SCROLL_RIGHT
        )
    )

    private fun defaultTermuxMappings(): Map<GamepadButton, MappedAction> = mapOf(
        GamepadButton.A to ActionPresets.ENTER,
        GamepadButton.B to ActionPresets.BACKSPACE,
        GamepadButton.X to ActionPresets.SLASH,
        GamepadButton.Y to ActionPresets.ESC,
        GamepadButton.L1 to ActionPresets.CTRL_C,
        GamepadButton.R1 to ActionPresets.SPACE,
        GamepadButton.L2 to ActionPresets.PAGE_UP,
        GamepadButton.R2 to ActionPresets.PAGE_DOWN,
        GamepadButton.RS_UP to ActionPresets.SCROLL_UP,
        GamepadButton.RS_DOWN to ActionPresets.SCROLL_DOWN
    )

    private fun persist(context: Context, config: GamepadConfigState) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        saveToPrefs(prefs, config.masterEnabled, config.profiles)
    }

    private fun saveToPrefs(
        prefs: android.content.SharedPreferences,
        masterEnabled: Boolean,
        profiles: List<AppProfile>
    ) {
        val array = JSONArray()
        for (profile in profiles) {
            val obj = JSONObject()
            obj.put("packageName", profile.packageName)
            obj.put("appLabel", profile.appLabel)
            obj.put("enabled", profile.enabled)
            val mapObj = JSONObject()
            for ((button, action) in profile.mappings) {
                mapObj.put(button.name, action.id)
            }
            obj.put("mappings", mapObj)
            array.put(obj)
        }
        prefs.edit()
            .putBoolean(KEY_INITIALIZED, true)
            .putBoolean(KEY_MASTER_ENABLED, masterEnabled)
            .putString(KEY_PROFILES_JSON, array.toString())
            .apply()
    }

    private fun parseProfiles(json: String?): List<AppProfile> {
        if (json.isNullOrBlank()) return defaultProfiles()
        return runCatching {
            val array = JSONArray(json)
            val result = mutableListOf<AppProfile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val pkg = obj.getString("packageName")
                val label = obj.optString("appLabel", pkg)
                val enabled = obj.optBoolean("enabled", true)
                val mappings = linkedMapOf<GamepadButton, MappedAction>()
                val mapObj = obj.optJSONObject("mappings")
                if (mapObj != null) {
                    val keys = mapObj.keys()
                    while (keys.hasNext()) {
                        val btnName = keys.next()
                        val actionId = mapObj.optString(btnName)
                        val btn = runCatching { GamepadButton.valueOf(btnName) }.getOrNull()
                        val action = ActionPresets.fromId(actionId)
                        if (btn != null && action != null) {
                            mappings[btn] = action
                        }
                    }
                }
                result += AppProfile(pkg, label, enabled, mappings)
            }
            if (result.isEmpty()) defaultProfiles() else result
        }.getOrElse { defaultProfiles() }
    }
}
