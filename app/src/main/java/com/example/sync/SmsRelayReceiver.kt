package com.example.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsRelayReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val grouped = LinkedHashMap<String, StringBuilder>()
        for (sms in messages) {
            val sender = sms.displayOriginatingAddress?.trim().orEmpty()
            val part = sms.displayMessageBody.orEmpty()
            if (sender.isNotEmpty() && part.isNotEmpty()) {
                grouped.getOrPut(sender) { StringBuilder() }.append(part)
            }
        }
        if (grouped.isEmpty()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val uid = Firebase.auth.currentUser?.uid
                if (uid.isNullOrBlank()) return@launch

                val prefs = LocalDevicePreferences(appContext)
                val settings = prefs.getSnapshot()
                if (!settings.syncMode.canActAsBridge || !settings.smsSyncEnabled) return@launch
                if (settings.e2eePassphrase.isBlank()) {
                    Log.w(TAG, "Skipping SMS relay: E2EE passphrase not configured on this handset")
                    return@launch
                }

                val key = BridgeCrypto.deriveKey(settings.e2eePassphrase, uid)
                val repository = BridgeLineRepository(appContext)

                for ((sender, bodyBuilder) in grouped) {
                    val body = bodyBuilder.toString().trim().take(2000)
                    if (body.isEmpty()) continue
                    val contactName = DeviceTelemetryHelper.resolveContactName(appContext, sender)
                    val encName = BridgeCrypto.encrypt(contactName.take(80), key)
                    val encBody = BridgeCrypto.encrypt(body, key)
                    val encPreview = BridgeCrypto.encrypt(body.take(160), key)

                    repository.syncIncomingSms(
                        userId = uid,
                        phoneNumber = sender,
                        encryptedContactName = encName,
                        encryptedBody = encBody,
                        encryptedPreview = encPreview,
                        sourceDeviceId = settings.deviceId,
                        sourceDeviceName = settings.deviceName,
                        incrementUnread = true,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to relay incoming SMS", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "SmsRelayReceiver"
    }
}
