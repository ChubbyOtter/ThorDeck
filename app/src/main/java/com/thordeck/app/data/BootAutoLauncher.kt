package com.thordeck.app.data

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import com.thordeck.app.MainActivity
import com.thordeck.app.service.ThorDeckAccessibilityService

object BootAutoLauncher {

    private const val PREFS_NAME = "thor_deck_prefs"
    private const val KEY_AUTO_LAUNCH_BOOT = "auto_launch_on_boot"
    private const val KEY_LAST_BOOT_COUNT = "last_launched_boot_count"
    private const val MAX_DISPLAY_RETRIES = 6
    private const val RETRY_INTERVAL_MS = 1_500L

    private val mainHandler = Handler(Looper.getMainLooper())

    fun isAutoLaunchEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_LAUNCH_BOOT, true)
    }

    fun setAutoLaunchEnabled(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_AUTO_LAUNCH_BOOT, enabled).apply()
    }

    fun markCurrentBootHandled(context: Context) {
        val bootCount = getBootCount(context)
        if (bootCount >= 0) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putInt(KEY_LAST_BOOT_COUNT, bootCount).apply()
        }
    }

    fun launchOnSecondaryIfNeeded(context: Context, delayMs: Long = 2_500L) {
        val appContext = context.applicationContext
        if (!isAutoLaunchEnabled(appContext)) return

        val bootCount = getBootCount(appContext)
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastLaunchedBoot = prefs.getInt(KEY_LAST_BOOT_COUNT, -1)

        if (bootCount >= 0 && bootCount == lastLaunchedBoot) {
            return
        }

        if (bootCount >= 0) {
            prefs.edit().putInt(KEY_LAST_BOOT_COUNT, bootCount).apply()
        }

        scheduleLaunchAttempt(appContext, attempt = 0, delayMs = delayMs)
    }

    private fun scheduleLaunchAttempt(appContext: Context, attempt: Int, delayMs: Long) {
        mainHandler.postDelayed({
            val secondaryDisplayId = findSecondaryDisplayId(appContext)
            if (secondaryDisplayId == null && attempt < MAX_DISPLAY_RETRIES) {
                scheduleLaunchAttempt(appContext, attempt + 1, RETRY_INTERVAL_MS)
                return@postDelayed
            }

            val targetDisplayId = secondaryDisplayId ?: Display.DEFAULT_DISPLAY
            val launcherContext = ThorDeckAccessibilityService.instance ?: appContext

            val intent = Intent(launcherContext, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
            }
            val options = ActivityOptions.makeBasic().apply {
                launchDisplayId = targetDisplayId
            }

            runCatching {
                launcherContext.startActivity(intent, options.toBundle())
            }
        }, delayMs)
    }

    private fun findSecondaryDisplayId(context: Context): Int? {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }?.displayId
    }

    private fun getBootCount(context: Context): Int {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }
}
