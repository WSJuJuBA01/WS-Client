package com.wsclient

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat

/** Автоподключение после перезагрузки устройства (если включено в настройках). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!AppSettings.bootConnect(context)) return
        if (ProfileStore.getAll(context).isEmpty()) return
        if (VpnService.prepare(context) != null) return

        val serviceIntent = Intent(context, VPNService::class.java).apply {
            action = VPNService.ACTION_START
        }

        runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
