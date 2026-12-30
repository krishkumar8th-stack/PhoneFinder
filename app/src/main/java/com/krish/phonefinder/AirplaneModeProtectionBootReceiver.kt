package com.krish.phonefinder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Restores the user-enabled, ongoing Airplane Mode monitor after reboot or app update.
 */
class AirplaneModeProtectionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                runCatching {
                    val serviceIntent = Intent(context, AirplaneModeProtectionService::class.java)
                        .setAction(AirplaneModeProtectionService.ACTION_START)
                    ContextCompat.startForegroundService(context, serviceIntent)
                    Log.i(TAG, "Airplane Mode protection restart requested: ${intent.action}")
                }.onFailure {
                    Log.e(TAG, "Unable to restore Airplane Mode protection", it)
                }
            }
        }
    }

    companion object {
        private const val TAG = "AirplaneModeProtection"
    }
}
