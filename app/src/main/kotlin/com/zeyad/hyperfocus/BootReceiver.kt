package com.zeyad.hyperfocus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("hyperfocus_ui", Context.MODE_PRIVATE)
        val autoStart = prefs.getBoolean("edge_enabled", true)
        if (autoStart && Settings.canDrawOverlays(context)) {
            try {
                context.startForegroundService(Intent(context, EdgeOverlayService::class.java))
            } catch (_: Throwable) {
            }
        }
    }
}
