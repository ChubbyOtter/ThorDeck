package com.thordeck.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.thordeck.app.data.BootAutoLauncher

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            BootAutoLauncher.launchOnSecondaryIfNeeded(context, delayMs = 3_000L)
        }
    }
}
