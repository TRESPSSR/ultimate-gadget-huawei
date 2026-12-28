/*  Copyright (C) 2026 UltimateGadget contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Persistent registry of custom Huawei Lite Wearable apps paired with the universal
 * Wear Engine (0x34) P2P bridge, global bridge settings, and an in-memory ring buffer
 * of live P2P events shared between the Compose Studio UI and the Play-flavor SSE server.
 */
object HuaweiCustomAppRegistry {
    const val PREFS_NAME = "huawei_custom_p2p_registry"

    private const val KEY_APPS = "registered_apps"
    private const val KEY_PHONE_PACKAGE = "default_phone_package"
    private const val KEY_PHONE_FINGERPRINT = "default_phone_fingerprint"
    private const val KEY_INTENT_API_ENABLED = "huawei_p2p_intent_api_enabled"
    private const val KEY_AUTO_DISCOVER = "auto_discover_watch_apps"
    private const val KEY_LOCAL_SERVER_ENABLED = "local_server_enabled"
    private const val KEY_LOCAL_SERVER_PORT = "local_server_port"
    private const val KEY_LOCAL_SERVER_TOKEN = "local_server_token"
    private const val KEY_STORE_URL = "custom_store_url"

    /** Matches HuaSideload's bridge.js PHONE_FINGERPRINT for drop-in watch-app compatibility. */
    const val DEFAULT_PHONE_FINGERPRINT =
        "CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E"

    const val DEFAULT_LOCAL_SERVER_PORT = 18421
    private const val MAX_LOG_ENTRIES = 200
    private const val TOKEN_BYTES = 24

    data class CustomWatchApp(
        val watchPackage: String,
        val watchFingerprint: String,
        val appName: String = "",
        val version: String = "",
        val phonePackageOverride: String = "",
        val phoneFingerprintOverride: String = "",
        val autoAck: Boolean = true,
        val lastSeenMs: Long = 0L,
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("watchPackage", watchPackage)
            put("watchFingerprint", watchFingerprint)
            put("appName", appName)
            put("version", version)
            put("phonePackageOverride", phonePackageOverride)
            put("phoneFingerprintOverride", phoneFingerprintOverride)
            put("autoAck", autoAck)
            put("lastSeenMs", lastSeenMs)
        }

        companion object {
            fun fromJson(obj: JSONObject): CustomWatchApp? {
                val pkg = obj.optString("watchPackage", "").trim()
                if (pkg.isEmpty()) return null
                return CustomWatchApp(
                    watchPackage = pkg,
                    watchFingerprint = obj.optString("watchFingerprint", "").trim(),
                    appName = obj.optString("appName", "").trim(),
                    version = obj.optString("version", "").trim(),
                    phonePackageOverride = obj.optString("phonePackageOverride", "").trim(),
                    phoneFingerprintOverride = obj.optString("phoneFingerprintOverride", "").trim(),
                    autoAck = obj.optBoolean("autoAck", true),
                    lastSeenMs = obj.optLong("lastSeenMs", 0L),
                )
            }
        }
    }

    data class P2PLogEntry(
        val id: Long,
        val timestampMs: Long,
        val deviceAddress: String,
        val direction: String, // "IN" or "OUT"
        val kind: String,      // "DATA", "PING", "ACK", "FILE", "INSTALL"
        val watchPackage: String,
        val phonePackage: String,
        val statusCode: Int,
        val payloadText: String,
        val payloadSize: Int,
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("timestampMs", timestampMs)
            put("deviceAddress", deviceAddress)
            put("direction", direction)
            put("kind", kind)
            put("watchPackage", watchPackage)
            put("phonePackage", phonePackage)
            put("statusCode", statusCode)
            put("payloadText", payloadText)
            put("payloadSize", payloadSize)
        }
    }

    fun interface P2PLogListener {
        fun onEntry(entry: P2PLogEntry)
    }

    private val lock = Any()
    private val nextLogId = AtomicLong(1L)
    private val logBuffer = ArrayDeque<P2PLogEntry>(MAX_LOG_ENTRIES)
    private val listeners = CopyOnWriteArrayList<P2PLogListener>()

    @Volatile
    private var pendingInstallPackage: String? = null
    @Volatile
    private var pendingInstallFingerprint: String? = null
    @Volatile
    private var pendingInstallName: String? = null
    @Volatile
    private var pendingInstallVersion: String? = null

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun addLogListener(listener: P2PLogListener) {
        listeners.addIfAbsent(listener)
    }

    @JvmStatic
    fun removeLogListener(listener: P2PLogListener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun setPendingInstallMetadata(
        packageName: String?,
        fingerprint: String?,
        appName: String?,
        version: String?,
    ) {
        pendingInstallPackage = packageName?.trim()?.takeIf { it.isNotEmpty() }
        pendingInstallFingerprint = fingerprint?.trim()?.takeIf { it.isNotEmpty() }
        pendingInstallName = appName?.trim()?.takeIf { it.isNotEmpty() }
        pendingInstallVersion = version?.trim()?.takeIf { it.isNotEmpty() }
    }

    @JvmStatic
    fun consumePendingInstallForPackage(context: Context, packageName: String?) {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val pendingPkg = pendingInstallPackage
        val pendingFp = pendingInstallFingerprint
        if (pendingPkg != null && pendingPkg == pkg) {
            upsertApp(
                context,
                CustomWatchApp(
                    watchPackage = pkg,
                    watchFingerprint = pendingFp ?: "",
                    appName = pendingInstallName ?: "",
                    version = pendingInstallVersion ?: "",
                    lastSeenMs = System.currentTimeMillis(),
                ),
            )
            pendingInstallPackage = null
            pendingInstallFingerprint = null
            pendingInstallName = null
            pendingInstallVersion = null
        }
    }

    @JvmStatic
    fun clearPendingInstall() {
        pendingInstallPackage = null
        pendingInstallFingerprint = null
        pendingInstallName = null
        pendingInstallVersion = null
    }

    @JvmStatic
    fun getDefaultPhonePackage(context: Context): String {
        val saved = prefs(context).getString(KEY_PHONE_PACKAGE, null)?.trim()
        return if (!saved.isNullOrEmpty()) saved else context.packageName
    }

    @JvmStatic
    fun setDefaultPhonePackage(context: Context, phonePackage: String) {
        prefs(context).edit().putString(KEY_PHONE_PACKAGE, phonePackage.trim()).apply()
    }

    @JvmStatic
    fun getDefaultPhoneFingerprint(context: Context): String {
        val saved = prefs(context).getString(KEY_PHONE_FINGERPRINT, null)?.trim()
        return if (!saved.isNullOrEmpty()) saved else DEFAULT_PHONE_FINGERPRINT
    }

    @JvmStatic
    fun setDefaultPhoneFingerprint(context: Context, phoneFingerprint: String) {
        prefs(context).edit().putString(KEY_PHONE_FINGERPRINT, phoneFingerprint.trim()).apply()
    }

    @JvmStatic
    fun isIntentApiEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_INTENT_API_ENABLED, false)

    @JvmStatic
    fun setIntentApiEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_INTENT_API_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun isAutoDiscoverEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_DISCOVER, true)

    @JvmStatic
    fun setAutoDiscoverEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_DISCOVER, enabled).apply()
    }

    @JvmStatic
    fun isLocalServerEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOCAL_SERVER_ENABLED, false)

    @JvmStatic
    fun setLocalServerEnabled(context: Context, enabled: Boolean) {
        if (enabled) {
            getOrCreateLocalServerToken(context)
        }
        prefs(context).edit().putBoolean(KEY_LOCAL_SERVER_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun getLocalServerPort(context: Context): Int {
        val port = prefs(context).getInt(KEY_LOCAL_SERVER_PORT, DEFAULT_LOCAL_SERVER_PORT)
        return if (port in 1024..65535) port else DEFAULT_LOCAL_SERVER_PORT
    }

    @JvmStatic
    fun setLocalServerPort(context: Context, port: Int) {
        val clamped = if (port in 1024..65535) port else DEFAULT_LOCAL_SERVER_PORT
        prefs(context).edit().putInt(KEY_LOCAL_SERVER_PORT, clamped).apply()
    }

    @JvmStatic
    fun getOrCreateLocalServerToken(context: Context): String {
        val existing = prefs(context).getString(KEY_LOCAL_SERVER_TOKEN, null)?.trim()
        if (!existing.isNullOrEmpty()) return existing
        return regenerateLocalServerToken(context)
    }

    @JvmStatic
    fun regenerateLocalServerToken(context: Context): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
        }
        val token = sb.toString()
        prefs(context).edit().putString(KEY_LOCAL_SERVER_TOKEN, token).apply()
        return token
    }

    @JvmStatic
    fun getStoreUrl(context: Context): String =
        prefs(context).getString(KEY_STORE_URL, "")?.trim() ?: ""

    @JvmStatic
    fun setStoreUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_STORE_URL, url.trim()).apply()
    }

    @JvmStatic
    fun getApps(context: Context): List<CustomWatchApp> {
        synchronized(lock) {
            val raw = prefs(context).getString(KEY_APPS, "[]") ?: "[]"
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<CustomWatchApp>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    CustomWatchApp.fromJson(obj)?.let(out::add)
                }
                out.sortedBy { it.watchPackage.lowercase(Locale.ROOT) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    @JvmStatic
    fun findApp(context: Context, watchPackage: String?): CustomWatchApp? {
        val key = watchPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return getApps(context).firstOrNull { it.watchPackage == key }
    }

    @JvmStatic
    fun upsertApp(context: Context, app: CustomWatchApp) {
        val pkg = app.watchPackage.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            val current = getApps(context).toMutableList()
            val idx = current.indexOfFirst { it.watchPackage == pkg }
            if (idx >= 0) {
                val prev = current[idx]
                current[idx] = CustomWatchApp(
                    watchPackage = pkg,
                    watchFingerprint = app.watchFingerprint.ifBlank { prev.watchFingerprint },
                    appName = app.appName.ifBlank { prev.appName },
                    version = app.version.ifBlank { prev.version },
                    phonePackageOverride = app.phonePackageOverride.ifBlank { prev.phonePackageOverride },
                    phoneFingerprintOverride = app.phoneFingerprintOverride.ifBlank { prev.phoneFingerprintOverride },
                    autoAck = app.autoAck,
                    lastSeenMs = if (app.lastSeenMs > 0L) app.lastSeenMs else prev.lastSeenMs,
                )
            } else {
                current.add(app.copy(watchPackage = pkg))
            }
            saveAppsLocked(context, current)
        }
    }

    @JvmStatic
    @JvmOverloads
    fun recordDiscoveredApp(
        context: Context,
        watchPackage: String?,
        watchFingerprint: String?,
        phonePackage: String? = null,
        phoneFingerprint: String? = null,
    ) {
        val pkg = watchPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!isAutoDiscoverEnabled(context)) return
        upsertApp(
            context,
            CustomWatchApp(
                watchPackage = pkg,
                watchFingerprint = watchFingerprint?.trim() ?: "",
                phonePackageOverride = phonePackage?.trim().orEmpty(),
                phoneFingerprintOverride = phoneFingerprint?.trim().orEmpty(),
                lastSeenMs = System.currentTimeMillis(),
            ),
        )
    }

    @JvmStatic
    fun removeApp(context: Context, watchPackage: String) {
        synchronized(lock) {
            val updated = getApps(context).filterNot { it.watchPackage == watchPackage }
            saveAppsLocked(context, updated)
        }
    }

    private fun saveAppsLocked(context: Context, apps: List<CustomWatchApp>) {
        val arr = JSONArray()
        for (app in apps) {
            arr.put(app.toJson())
        }
        prefs(context).edit().putString(KEY_APPS, arr.toString()).apply()
    }

    @JvmStatic
    fun recordLog(
        context: Context?,
        deviceAddress: String?,
        direction: String,
        kind: String,
        watchPackage: String?,
        phonePackage: String?,
        statusCode: Int,
        payloadText: String?,
        payloadSize: Int,
    ): P2PLogEntry {
        val entry = P2PLogEntry(
            id = nextLogId.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            deviceAddress = deviceAddress ?: "",
            direction = direction,
            kind = kind,
            watchPackage = watchPackage ?: "",
            phonePackage = phonePackage ?: "",
            statusCode = statusCode,
            payloadText = payloadText ?: "",
            payloadSize = payloadSize,
        )
        synchronized(lock) {
            while (logBuffer.size >= MAX_LOG_ENTRIES) {
                logBuffer.removeFirst()
            }
            logBuffer.addLast(entry)
        }
        for (listener in listeners) {
            try {
                listener.onEntry(entry)
            } catch (_: Exception) {
                // Keep delivering to remaining listeners.
            }
        }
        HuaweiDevEvents.emitP2PLogUpdated(context, deviceAddress)
        return entry
    }

    @JvmStatic
    fun getLogs(sinceId: Long = 0L): List<P2PLogEntry> {
        synchronized(lock) {
            if (sinceId <= 0L) return logBuffer.toList()
            return logBuffer.filter { it.id > sinceId }
        }
    }

    @JvmStatic
    fun clearLogs() {
        synchronized(lock) {
            logBuffer.clear()
        }
    }

    @JvmStatic
    fun resolvePhonePackage(context: Context, watchPackage: String?, explicit: String?): String {
        val direct = explicit?.trim()
        if (!direct.isNullOrEmpty()) return direct
        val override = findApp(context, watchPackage)?.phonePackageOverride?.trim()
        if (!override.isNullOrEmpty()) return override
        return getDefaultPhonePackage(context)
    }

    @JvmStatic
    fun resolvePhoneFingerprint(context: Context, watchPackage: String?, explicit: String?): String {
        val direct = explicit?.trim()
        if (!direct.isNullOrEmpty()) return direct
        val override = findApp(context, watchPackage)?.phoneFingerprintOverride?.trim()
        if (!override.isNullOrEmpty()) return override
        return getDefaultPhoneFingerprint(context)
    }

    @JvmStatic
    fun resolveWatchFingerprint(context: Context, watchPackage: String?, explicit: String?): String {
        val direct = explicit?.trim()
        if (!direct.isNullOrEmpty()) return direct
        return findApp(context, watchPackage)?.watchFingerprint?.trim() ?: ""
    }

    @JvmStatic
    fun shouldAutoAck(context: Context, watchPackage: String?): Boolean {
        val app = findApp(context, watchPackage)
        return app?.autoAck ?: true
    }
}
