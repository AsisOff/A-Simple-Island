package com.liquidcrystal.app.media

import android.content.Context
import android.content.Intent
import com.liquidcrystal.app.data.Prefs

/**
 * Manual player choice. With a live session the listener reconnects to it
 * through the pin; without one the app is simply launched and the listener
 * connects automatically when it publishes a session. Never fakes a session.
 */
fun selectPlayer(context: Context, prefs: Prefs, packageName: String?, hasSession: Boolean) {
    if (packageName == null) {
        prefs.pinnedPackage = ""
        MediaSessionListener.instance?.refreshNow()
        return
    }
    prefs.pinnedPackage = packageName
    prefs.manualPlayerPackages = prefs.manualPlayerPackages + packageName
    if (hasSession) {
        MediaSessionListener.instance?.refreshNow()
        return
    }
    val launch = context.packageManager.getLaunchIntentForPackage(packageName)
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launch) }
    }
    // Refresh so the pinned/installed row appears even before a session exists.
    MediaSessionListener.instance?.refreshNow()
}
