package com.thordeck.app.data

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.Display

object DeckActions {

    private const val TERMUX_PACKAGE = "com.termux"

    fun openTermuxOnTopScreen(context: Context): Result<Unit> {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
            ?: return Result.failure(IllegalStateException("Termux ($TERMUX_PACKAGE) is not installed"))

        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )

        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = Display.DEFAULT_DISPLAY
        }

        return runCatching {
            context.startActivity(launchIntent, options.toBundle())
        }
    }

    fun openWirelessDebuggingSettings(context: Context): Result<Unit> {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = Display.DEFAULT_DISPLAY
        }
        return runCatching {
            context.startActivity(intent, options.toBundle())
        }.recoverCatching {
            context.startActivity(intent)
        }
    }

    fun openAccessibilitySettings(context: Context): Result<Unit> {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val options = ActivityOptions.makeBasic().apply {
            launchDisplayId = Display.DEFAULT_DISPLAY
        }
        return runCatching {
            context.startActivity(intent, options.toBundle())
        }.recoverCatching {
            context.startActivity(intent)
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
