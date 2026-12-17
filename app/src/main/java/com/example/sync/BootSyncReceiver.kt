package com.example.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.LocalDevicePreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val uid = Firebase.auth.currentUser?.uid
                if (uid.isNullOrBlank()) return@launch
                val settings = LocalDevicePreferences(appContext).getSnapshot()
                if (settings.setupCompleted && settings.liveSyncEnabled) {
                    BridgeLineSyncService.start(appContext)
                }
            } catch (e: Exception) {
                Log.w("BootSyncReceiver", "Could not resume sync service: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
