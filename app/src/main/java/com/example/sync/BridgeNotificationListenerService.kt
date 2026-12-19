package com.example.sync

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.crypto.BridgeCrypto
import com.example.data.BridgeLineRepository
import com.example.data.LocalDevicePreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class BridgeNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        val pkg = posted.packageName.orEmpty()
        if (pkg.isBlank() || pkg == applicationContext.packageName) return

        val notification = posted.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val (title, body) = extractTitleAndBody(extras)
        if (title.isBlank() && body.isBlank()) return

        // Deduplicate rapid notification updates within 3 seconds
        val fingerprint = "$pkg|$title|$body"
        val now = System.currentTimeMillis()
        val previous = recentFingerprints[fingerprint]
        if (previous != null && now - previous < 3_000L) return
        recentFingerprints[fingerprint] = now
        if (recentFingerprints.size > 100) {
            recentFingerprints.entries.removeIf { now - it.value > 15_000L }
        }

        val appName = resolveAppName(pkg)

        scope.launch {
            try {
                val uid = Firebase.auth.currentUser?.uid
                if (uid.isNullOrBlank()) return@launch

                val prefs = LocalDevicePreferences(applicationContext)
                val settings = prefs.getSnapshot()
                if (!settings.syncMode.canActAsBridge || !settings.notifSyncEnabled) return@launch
                if (settings.e2eePassphrase.isBlank()) return@launch

                // Prevent double alerts: if this notification is from the SMS app for a text
                // we just synced via SMS_RECEIVED, skip duplicating it into Alerts.
                if (settings.smsSyncEnabled && DeviceTelemetryHelper.isSmsAppPackage(applicationContext, pkg)) {
                    kotlinx.coroutines.delay(450L)
                    if (SmsRelayReceiver.wasRecentlyRelayed(body)) {
                        return@launch
                    }
                }

                val repository = BridgeLineRepository(applicationContext)
                val cachedMode = AppRuleCache.getMode(uid, pkg)
                val cachedCount = AppRuleCache.getKnownCount(uid, pkg)
                if (cachedMode == com.example.data.model.AppAlertMode.OFF) {
                    return@launch
                }
                val ruleKnownExists = cachedMode != null && cachedCount != null
                if (cachedMode == null) {
                    val allowed = repository.isAppSyncEnabled(uid, pkg, appName)
                    if (!allowed) {
                        AppRuleCache.put(uid, pkg, com.example.data.model.AppAlertMode.OFF, count = 0L)
                        return@launch
                    }
                    AppRuleCache.put(uid, pkg, com.example.data.model.AppAlertMode.ON, count = 0L)
                }

                val key = BridgeCrypto.deriveKey(settings.e2eePassphrase, uid)
                val encTitle = BridgeCrypto.encrypt(title.ifBlank { appName }.take(200), key)
                val encBody = BridgeCrypto.encrypt(body.ifBlank { title }.take(1200), key)
                val truePostedAt = posted.postTime.takeIf { it > 0L } ?: now

                val result = repository.recordSyncedNotification(
                    userId = uid,
                    packageName = pkg,
                    appName = appName,
                    encryptedTitle = encTitle,
                    encryptedBody = encBody,
                    sourceDeviceId = settings.deviceId,
                    sourceDeviceName = settings.deviceName,
                    postedAtMillis = truePostedAt,
                    knownRuleExists = ruleKnownExists,
                    knownRuleCount = cachedCount,
                    knownRuleMode = cachedMode,
                )
                if (result.isSuccess && result.getOrNull() != "muted") {
                    AppRuleCache.incrementCount(uid, pkg)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to sync notification from $pkg: ${e.message}")
            }
        }
    }

    private fun extractTitleAndBody(extras: Bundle): Pair<String, String> {
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
        val title = rawTitle?.toString()?.trim().orEmpty()

        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
            .orEmpty()

        @Suppress("DEPRECATION")
        val messagingLines = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { item ->
                val bundle = item as? Bundle ?: return@mapNotNull null
                val sender = bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
                val msgText = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
                when {
                    sender.isNotBlank() && msgText.isNotBlank() -> "$sender: $msgText"
                    msgText.isNotBlank() -> msgText
                    else -> null
                }
            }
            .orEmpty()

        val body = when {
            messagingLines.isNotEmpty() -> messagingLines.takeLast(3).joinToString("\n")
            bigText.isNotBlank() -> bigText
            lines.isNotEmpty() -> lines.takeLast(4).joinToString("\n")
            text.isNotBlank() -> text
            else -> subText
        }

        return title to body
    }

    private fun resolveAppName(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString().trim().take(80)
                .ifEmpty { packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }.take(80)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "BridgeNotifListener"
    }
}
