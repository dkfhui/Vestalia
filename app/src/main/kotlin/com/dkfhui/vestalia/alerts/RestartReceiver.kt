package com.dkfhui.vestalia.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dkfhui.vestalia.VestaliaApplication

/** Carries on watching after the phone restarts or the app is updated. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as VestaliaApplication
        // The service stops itself if it turns out that nobody is signed in.
        if (app.alerts.state.value.waiting().isNotEmpty() || app.lockScreen.on.value) AlertService.start(context)
    }
}
