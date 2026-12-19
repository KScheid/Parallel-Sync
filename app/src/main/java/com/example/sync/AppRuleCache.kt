package com.example.sync

import com.example.data.model.AppAlertMode
import com.example.data.model.AppSyncRule
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, UID-scoped in-memory cache of per-app notification rules
 * (ON / SILENT / OFF only — no message or notification content is stored).
 *
 * Wiped immediately whenever the signed-in user changes or signs out.
 */
object AppRuleCache {
    @Volatile
    private var cachedUserId: String? = null
    private val modesByPackage = ConcurrentHashMap<String, AppAlertMode>()
    private val countsByPackage = ConcurrentHashMap<String, Long>()

    @Synchronized
    fun replaceAll(userId: String, rules: List<AppSyncRule>) {
        if (cachedUserId != userId) {
            modesByPackage.clear()
            countsByPackage.clear()
            cachedUserId = userId
        }
        val nextModes = HashMap<String, AppAlertMode>(rules.size)
        val nextCounts = HashMap<String, Long>(rules.size)
        rules.forEach { rule ->
            if (rule.packageName.isNotBlank()) {
                nextModes[rule.packageName] = rule.parsedAlertMode
                nextCounts[rule.packageName] = rule.notificationCount
            }
        }
        modesByPackage.clear()
        modesByPackage.putAll(nextModes)
        countsByPackage.clear()
        countsByPackage.putAll(nextCounts)
    }

    @Synchronized
    fun put(userId: String, packageName: String, mode: AppAlertMode, count: Long? = null) {
        if (packageName.isBlank()) return
        if (cachedUserId != userId) {
            modesByPackage.clear()
            countsByPackage.clear()
            cachedUserId = userId
        }
        modesByPackage[packageName] = mode
        if (count != null) {
            countsByPackage[packageName] = count
        }
    }

    @Synchronized
    fun incrementCount(userId: String, packageName: String) {
        if (cachedUserId != userId || packageName.isBlank()) return
        val current = countsByPackage[packageName] ?: return
        countsByPackage[packageName] = (current + 1L).coerceAtMost(1_000_000L)
    }

    @Synchronized
    fun getMode(userId: String, packageName: String): AppAlertMode? {
        if (cachedUserId != userId) return null
        return modesByPackage[packageName]
    }

    @Synchronized
    fun getKnownCount(userId: String, packageName: String): Long? {
        if (cachedUserId != userId) return null
        return countsByPackage[packageName]
    }

    @Synchronized
    fun clear() {
        cachedUserId = null
        modesByPackage.clear()
        countsByPackage.clear()
    }
}
