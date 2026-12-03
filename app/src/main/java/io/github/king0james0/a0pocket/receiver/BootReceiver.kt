package io.github.king0james0.a0pocket.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.service.A0PocketService
import io.github.king0james0.a0pocket.util.LogCollector

class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        LogCollector.init(context)
        ConfigManager.init(context)
        if (!ConfigManager.isConfigured()) {
            LogCollector.d(TAG, "boot: not configured, skipping service start")
            return
        }
        // Default-off opt-in (#5). Previously the service auto-launched on
        // every reboot the moment serviceEnabled went true (which happens
        // the first time the app starts the service), reanimating the
        // persistent FGS notification. Now the service only starts on
        // boot if the user has explicitly opted in.
        if (!ConfigManager.autoStartOnBoot) {
            LogCollector.d(TAG, "boot: auto-start disabled, skipping")
            return
        }
        if (!ConfigManager.serviceEnabled) {
            LogCollector.d(TAG, "boot: service disabled by user, skipping")
            return
        }
        LogCollector.d(TAG, "boot: auto-starting A0PocketService")
        A0PocketService.start(context)
    }
}
