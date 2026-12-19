package com.example.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.example.data.model.MessageDirection
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class SmsRelayReceiver : BroadcastReceiver() {

    private data class IncomingGroup(
        val body: StringBuilder = StringBuilder(),
        var timestampMillis: Long = 0L,
    )

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val grouped = LinkedHashMap<String, IncomingGroup>()
        val now = System.currentTimeMillis()
        for (sms in messages) {
            val sender = sms.displayOriginatingAddress?.trim().orEmpty()
            val part = sms.displayMessageBody.orEmpty()
            val ts = sms.timestampMillis.takeIf { it > 0L } ?: now
            if (sender.isNotEmpty() && part.isNotEmpty()) {
                val entry = grouped.getOrPut(sender) { IncomingGroup(timestampMillis = ts) }
                entry.body.append(part)
                if (ts > entry.timestampMillis) entry.timestampMillis = ts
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
                    Log.w(TAG, "Skipping SMS relay: passphrase not configured on this phone")
                    return@launch
                }

                val key = BridgeCrypto.deriveKey(settings.e2eePassphrase, uid)
                val repository = BridgeLineRepository(appContext)

                for ((sender, group) in grouped) {
                    val body = group.body.toString().trim().take(2000)
                    if (body.isEmpty()) continue
                    recordRecentlyRelayedSms(body)

                    val contactName = DeviceTelemetryHelper.resolveContactName(appContext, sender)
                    val encName = BridgeCrypto.encrypt(contactName.take(80), key)
                    val encBody = BridgeCrypto.encrypt(body, key)
                    val encPreview = BridgeCrypto.encrypt(body.take(160), key)
                    val msgId = BridgeLineRepository.buildSmsMessageId(
                        phoneNumber = sender,
                        direction = MessageDirection.INCOMING_SMS,
                        sentAtMillis = group.timestampMillis,
                        body = body,
                    )

                    repository.syncIncomingSms(
                        userId = uid,
                        phoneNumber = sender,
                        encryptedContactName = encName,
                        encryptedBody = encBody,
                        encryptedPreview = encPreview,
                        sourceDeviceId = settings.deviceId,
                        sourceDeviceName = settings.deviceName,
                        incrementUnread = true,
                        sentAtMillis = group.timestampMillis,
                        deterministicMessageId = msgId,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to relay incoming SMS", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "SmsRelayReceiver"
        private val recentRelayedSmsBodies = ConcurrentHashMap<String, Long>()

        fun recordRecentlyRelayedSms(body: String) {
            val normalized = normalizeBody(body)
            if (normalized.isEmpty()) return
            val now = System.currentTimeMillis()
            recentRelayedSmsBodies[normalized] = now
            if (recentRelayedSmsBodies.size > 50) {
                recentRelayedSmsBodies.entries.removeIf { now - it.value > 45_000L }
            }
        }

        fun wasRecentlyRelayed(notificationBody: String): Boolean {
            val normalizedNotif = normalizeBody(notificationBody)
            if (normalizedNotif.isEmpty()) return false
            val now = System.currentTimeMillis()
            return recentRelayedSmsBodies.entries.any { (smsBody, ts) ->
                if ((now - ts) > 30_000L) return@any false
                if (normalizedNotif == smsBody) return@any true
                val shorterLen = minOf(normalizedNotif.length, smsBody.length)
                shorterLen >= 6 && (normalizedNotif.contains(smsBody) || smsBody.contains(normalizedNotif))
            }
        }

        private fun normalizeBody(text: String): String =
            text.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}
