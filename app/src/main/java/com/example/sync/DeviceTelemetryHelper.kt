package com.example.sync

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.model.CallDirectionType
import com.example.data.model.RingerModeState

data class DeviceTelemetry(
    val batteryPercent: Long,
    val charging: Boolean,
    val ringerMode: RingerModeState,
    val networkType: String,
)

data class LocalSmsEntry(
    val address: String,
    val contactName: String,
    val body: String,
    val incoming: Boolean,
    val dateMillis: Long,
)

data class LocalCallLogEntry(
    val phoneNumber: String,
    val contactName: String,
    val callType: CallDirectionType,
    val durationSeconds: Long,
    val dateMillis: Long,
)

object DeviceTelemetryHelper {
    private const val TAG = "DeviceTelemetry"

    fun collectTelemetry(context: Context): DeviceTelemetry {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100L) / scale).coerceIn(0L, 100L) else -1L
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = when (audioManager?.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> RingerModeState.NORMAL
            AudioManager.RINGER_MODE_VIBRATE -> RingerModeState.VIBRATE
            AudioManager.RINGER_MODE_SILENT -> RingerModeState.SILENT
            else -> RingerModeState.UNKNOWN
        }

        val networkType = detectNetworkType(context)
        return DeviceTelemetry(
            batteryPercent = batteryPct,
            charging = charging,
            ringerMode = ringerMode,
            networkType = networkType,
        )
    }

    private fun detectNetworkType(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "Unknown"
        val network = cm.activeNetwork ?: return "Offline"
        val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Online"
        }
    }

    fun hasSmsReceivePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSmsReadPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSmsSendPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val expectedComponent = ComponentName(
            context,
            BridgeNotificationListenerService::class.java
        )
        return enabledListeners.split(':').any { entry ->
            val parsed = ComponentName.unflattenFromString(entry)
            parsed == expectedComponent
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open notification listener settings: ${e.message}")
        }
    }

    fun openAppInfoSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open app info settings: ${e.message}")
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @android.annotation.SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(directIntent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to open battery optimization settings: ${e.message}")
            }
        }
    }

    fun hasDndAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return true
        return nm.isNotificationPolicyAccessGranted
    }

    fun openDndAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open Do Not Disturb settings: ${e.message}")
        }
    }

    fun isSmsAppPackage(context: Context, packageName: String): Boolean {
        val defaultSmsPkg = try {
            Telephony.Sms.getDefaultSmsPackage(context)
        } catch (_: Exception) {
            null
        }
        if (!defaultSmsPkg.isNullOrBlank() && defaultSmsPkg.equals(packageName, ignoreCase = true)) {
            return true
        }
        return packageName in KNOWN_SMS_PACKAGES
    }

    private val KNOWN_SMS_PACKAGES = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.android.messaging",
    )

    fun resolveContactName(context: Context, phoneNumber: String): String {
        val clean = phoneNumber.trim()
        if (clean.isEmpty() || !hasContactsPermission(context)) return clean
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(clean)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() } ?: clean
                } else clean
            } ?: clean
        } catch (_: Exception) {
            clean
        }
    }

    fun sendCarrierSms(context: Context, phoneNumber: String, messageBody: String): Result<Unit> {
        if (!hasSmsSendPermission(context)) {
            return Result.failure(SecurityException("SEND_SMS permission not granted on bridge phone"))
        }
        val cleanNumber = phoneNumber.trim()
        val cleanBody = messageBody.trim()
        if (cleanNumber.isEmpty() || cleanBody.isEmpty()) {
            return Result.failure(IllegalArgumentException("Recipient number and message cannot be empty"))
        }
        return try {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(cleanBody)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanNumber, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanNumber, null, cleanBody, null, null)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Carrier SMS send failed", e)
            Result.failure(e)
        }
    }

    fun readRecentSmsInbox(context: Context, limit: Int = 25): Result<List<LocalSmsEntry>> {
        if (!hasSmsReadPermission(context)) {
            return Result.failure(SecurityException("READ_SMS permission not granted on bridge phone"))
        }
        return try {
            val entries = mutableListOf<LocalSmsEntry>()
            val projection = arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.TYPE,
                Telephony.Sms.DATE,
            )
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext() && entries.size < limit) {
                    val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().trim() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty().trim() else ""
                    val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    if (address.isNotEmpty() && body.isNotEmpty() &&
                        (type == Telephony.Sms.MESSAGE_TYPE_INBOX || type == Telephony.Sms.MESSAGE_TYPE_SENT)
                    ) {
                        val isIncoming = type == Telephony.Sms.MESSAGE_TYPE_INBOX
                        entries.add(
                            LocalSmsEntry(
                                address = address,
                                contactName = resolveContactName(context, address),
                                body = body,
                                incoming = isIncoming,
                                dateMillis = date,
                            )
                        )
                    }
                }
            }
            Result.success(entries.reversed())
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading SMS inbox", e)
            Result.failure(e)
        }
    }

    fun readRecentCallLogs(context: Context, limit: Int = 40): Result<List<LocalCallLogEntry>> {
        if (!hasCallLogPermission(context)) {
            return Result.failure(SecurityException("READ_CALL_LOG permission not granted on this device"))
        }
        return try {
            val entries = mutableListOf<LocalCallLogEntry>()
            val projection = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
            )
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                while (cursor.moveToNext() && entries.size < limit) {
                    val rawNumber = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                    val number = rawNumber.ifEmpty { "Unknown Number" }
                    val cachedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val contactName = cachedName.ifEmpty {
                        if (rawNumber.isNotEmpty()) resolveContactName(context, rawNumber) else "Unknown Caller"
                    }
                    val rawType = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                    val callType = when (rawType) {
                        CallLog.Calls.OUTGOING_TYPE -> CallDirectionType.OUTGOING
                        CallLog.Calls.MISSED_TYPE -> CallDirectionType.MISSED
                        CallLog.Calls.REJECTED_TYPE -> CallDirectionType.REJECTED
                        CallLog.Calls.BLOCKED_TYPE -> CallDirectionType.BLOCKED
                        CallLog.Calls.VOICEMAIL_TYPE -> CallDirectionType.VOICEMAIL
                        else -> CallDirectionType.INCOMING
                    }
                    val dateMillis = if (dateIdx >= 0) cursor.getLong(dateIdx).coerceAtLeast(0L) else 0L
                    val duration = if (durIdx >= 0) cursor.getLong(durIdx).coerceIn(0L, 864000L) else 0L
                    entries.add(
                        LocalCallLogEntry(
                            phoneNumber = number,
                            contactName = contactName,
                            callType = callType,
                            durationSeconds = duration,
                            dateMillis = dateMillis,
                        )
                    )
                }
            }
            Result.success(entries)
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading call log", e)
            Result.failure(e)
        }
    }

    fun setRingerMode(context: Context, target: RingerModeState): Result<String> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return Result.failure(IllegalStateException("AudioManager unavailable"))
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (target == RingerModeState.SILENT &&
            notifManager != null &&
            !notifManager.isNotificationPolicyAccessGranted
        ) {
            return Result.failure(
                SecurityException("Do Not Disturb access required on this phone to switch to Silent")
            )
        }
        return try {
            val mode = when (target) {
                RingerModeState.NORMAL -> AudioManager.RINGER_MODE_NORMAL
                RingerModeState.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                RingerModeState.SILENT -> AudioManager.RINGER_MODE_SILENT
                RingerModeState.UNKNOWN -> AudioManager.RINGER_MODE_NORMAL
            }
            audioManager.ringerMode = mode
            Result.success("Ringer switched to ${target.label}")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun playFindPhoneChime(context: Context, overrideSilent: Boolean = false): Result<String> {
        return try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (overrideSilent && ringtone != null) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            ringtone?.play()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                try {
                    if (ringtone?.isPlaying == true) ringtone.stop()
                } catch (_: Exception) {
                }
            }, 4000L)
            val msg = if (overrideSilent) {
                "Played locate chime loudly (alarm stream) for 4 seconds"
            } else {
                "Played locate chime for 4 seconds"
            }
            Result.success(msg)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
