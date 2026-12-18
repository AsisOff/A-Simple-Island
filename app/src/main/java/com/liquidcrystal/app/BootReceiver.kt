package com.liquidcrystal.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.island.IslandService

/**
 * BOOT_COMPLETED handler. Android 12+ (stricter on 15+) forbids starting
 * foreground services from the background at boot, so this only does the
 * lightweight, legal part: restore preferences and, if the island was on
 * and overlay is granted, try to re-show it. The NotificationListenerService
 * is bound by the system itself once the user enabled it, and the local
 * player is never auto-started.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs.get(context)
        if (!prefs.startAtBoot || !prefs.islandEnabled) return
        if (!Settings.canDrawOverlays(context)) return
        runCatching { IslandService.start(context) }
        // Background-start failures are expected on some OEM builds; the
        // island reappears next time the user opens the app. No UI is opened.
    }
}
