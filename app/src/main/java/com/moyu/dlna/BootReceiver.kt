package com.moyu.dlna

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.moyu.dlna.dlna.DlnaForegroundService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Settings.init(context)
        if (Settings.bootStart) {
            DlnaForegroundService.start(context)
        }
    }
}
