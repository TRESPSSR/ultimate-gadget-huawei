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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiConstants
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.Alarm as AlarmModel
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.SendGpsAndTimeToDeviceRequest
import nodomain.freeyourgadget.gadgetbridge.webview.CurrentPosition
import org.json.JSONObject
import org.slf4j.LoggerFactory
import java.util.Locale
import kotlin.math.abs

/**
 * Controls real Huawei Watch GT 5 Pro OPSEC/NVG hardware settings over Gadgetbridge BLE:
 *  - Kills optical HR/SpO2/TruSleep/Stress/Arrhythmia/SkinTemp LEDs
 *  - Kills Lift-to-Wake & sets DND automatic
 *  - Disables phone notifications for Stealth Mode & optionally disconnects BLE
 *  - Schedules silent vibrating native alarms & triggers emergency kill switch
 *
 * Snapshots original per-device Huawei SharedPreferences so toggling modes off restores defaults cleanly.
 */
object TactixOpsecController {
    private val LOG = LoggerFactory.getLogger(TactixOpsecController::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val OPTICAL_BOOL_KEYS = listOf(
        DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE,
        HuaweiConstants.PREF_HUAWEI_HEART_RATE_REALTIME_MODE,
        DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE,
        HuaweiConstants.PREF_HUAWEI_TRUSLEEP,
        HuaweiConstants.PREF_HUAWEI_SLEEP_BREATH,
        HuaweiConstants.PREF_HUAWEI_STRESS_SWITCH,
        HuaweiConstants.PREF_HUAWEI_ARRHYTHMIA_AUTOMATIC,
        HuaweiConstants.PREF_HUAWEI_CONTINUOUS_SKIN_TEMPERATURE_MEASUREMENT,
    )

    private val LIFT_BOOL_KEYS = listOf(
        DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED,
        DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_LIFT_WRIST,
    )

    private val ALL_BOOL_KEYS = OPTICAL_BOOL_KEYS + LIFT_BOOL_KEYS + DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE

    private fun ensureSnapshot(ctx: Context, mac: String) {
        if (!TactixStore.getNormalPrefsSnapshotJson(ctx).isNullOrBlank()) return
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val snap = JSONObject()
        for (k in ALL_BOOL_KEYS) {
            snap.put(k, prefs.getBoolean(k, false))
        }
        snap.put(
            DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB,
            prefs.getString(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB, "off") ?: "off",
        )
        TactixStore.setNormalPrefsSnapshotJson(ctx, snap.toString())
    }

    private fun dispatchConfigs(sp: HuaweiSupportProvider, changedKeys: List<String>) {
        if (changedKeys.isEmpty()) return
        mainHandler.post {
            for (key in changedKeys) {
                runCatching { sp.onSendConfiguration(key) }
                    .onFailure { LOG.warn("Failed sending Huawei OPSEC config key={}", key, it) }
            }
        }
    }

    fun applyNvgBlackout(
        ctx: Context,
        sp: HuaweiSupportProvider,
        enable: Boolean,
        brightness: Int = TactixStore.getWatchNvgBrightness(ctx),
    ) {
        val mac = sp.device.address
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val changed = mutableListOf<String>()

        if (enable) {
            ensureSnapshot(ctx, mac)
            val editor = prefs.edit()
            for (k in OPTICAL_BOOL_KEYS + LIFT_BOOL_KEYS) {
                if (prefs.getBoolean(k, false)) changed.add(k)
                editor.putBoolean(k, false)
            }
            // Always dispatch core optical + DND + lift keys so hardware matches even if pref defaulted false.
            val forced = listOf(
                DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE,
                DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE,
                DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED,
                DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB,
            )
            editor.putString(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB, "automatic")
            editor.apply()
            for (k in forced) if (k !in changed) changed.add(k)

            TactixStore.setNightVision(ctx, true)
            TactixStore.setWatchSensorsKilled(ctx, true)
            TactixStore.setWatchNvgBrightness(ctx, brightness)
            TactixStore.setLastWatchStatus(ctx, "NVG blackout ON (LEDs/Lift off)")
        } else {
            val keepBlackout = TactixStore.isStealthMode(ctx)
            TactixStore.setNightVision(ctx, false)
            TactixStore.setWatchNvgBrightness(ctx, brightness)
            if (!keepBlackout) {
                restoreKeys(ctx, mac, OPTICAL_BOOL_KEYS + LIFT_BOOL_KEYS + DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB, changed)
                TactixStore.setWatchSensorsKilled(ctx, false)
                TactixStore.setNormalPrefsSnapshotJson(ctx, null)
                TactixStore.setLastWatchStatus(ctx, "NVG blackout OFF (defaults restored)")
            } else {
                TactixStore.setLastWatchStatus(ctx, "NVG off (Stealth remains active)")
            }
        }

        dispatchConfigs(sp, changed)
        HuaweiTactixRouter.pushWatchConfig(ctx, sp)
    }

    fun applyStealthMode(
        ctx: Context,
        sp: HuaweiSupportProvider,
        enable: Boolean,
        disconnectBle: Boolean,
    ) {
        val mac = sp.device.address
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val changed = mutableListOf<String>()

        if (enable) {
            ensureSnapshot(ctx, mac)
            val editor = prefs.edit()
            for (k in ALL_BOOL_KEYS) {
                if (prefs.getBoolean(k, false)) changed.add(k)
                editor.putBoolean(k, false)
            }
            editor.putString(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB, "automatic")
            editor.apply()
            for (k in listOf(
                DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE,
                DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE,
                DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED,
                DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB,
                DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE,
            )) {
                if (k !in changed) changed.add(k)
            }

            TactixStore.setStealthMode(ctx, true)
            TactixStore.setNightVision(ctx, true)
            TactixStore.setWatchSensorsKilled(ctx, true)
            TactixStore.setAutoTileReply(ctx, false)
            TactixStore.setWatchGpsMode(ctx, WatchGpsMode.OFF.wireValue)
            TactixStore.setLastWatchStatus(ctx, if (disconnectBle) "Stealth armed · cutting BLE" else "Stealth armed")

            dispatchConfigs(sp, changed)
            HuaweiTactixRouter.pushWatchConfig(ctx, sp)
            if (disconnectBle) {
                mainHandler.postDelayed({
                    runCatching { GBApplication.deviceService(sp.device).disconnect() }
                        .onFailure { LOG.warn("Stealth BLE disconnect failed", it) }
                }, 800L)
            }
        } else {
            TactixStore.setStealthMode(ctx, false)
            val keepNvg = TactixStore.isNightVision(ctx)
            val keysToRestore = if (keepNvg) {
                listOf(DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE)
            } else {
                ALL_BOOL_KEYS + DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB
            }
            restoreKeys(ctx, mac, keysToRestore, changed)
            if (!keepNvg) {
                TactixStore.setWatchSensorsKilled(ctx, false)
                TactixStore.setNormalPrefsSnapshotJson(ctx, null)
            }
            TactixStore.setWatchGpsMode(ctx, WatchGpsMode.ONE_SHOT.wireValue)
            TactixStore.setLastWatchStatus(ctx, "Stealth OFF")
            dispatchConfigs(sp, changed)
            HuaweiTactixRouter.pushWatchConfig(ctx, sp)
        }
    }

    private fun restoreKeys(ctx: Context, mac: String, keys: List<String>, changed: MutableList<String>) {
        val raw = TactixStore.getNormalPrefsSnapshotJson(ctx) ?: return
        val snap = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val editor = prefs.edit()
        for (k in keys) {
            if (!snap.has(k)) continue
            if (k == DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB) {
                val orig = snap.optString(k, "off")
                editor.putString(k, orig)
                changed.add(k)
            } else {
                val orig = snap.optBoolean(k, false)
                // Avoid triggering Huawei stress calibration error toast unless user had it on originally.
                if (k == HuaweiConstants.PREF_HUAWEI_STRESS_SWITCH && !orig) continue
                editor.putBoolean(k, orig)
                changed.add(k)
            }
        }
        editor.apply()
    }

    fun scheduleSilentWatchAlarm(
        ctx: Context,
        device: GBDevice,
        hour: Int,
        minute: Int,
        label: String,
    ): Result<String> = runCatching {
        val all = DBHelper.getAlarmsWithDefaults(device)
        val slot = all.firstOrNull { !it.unused && (it.title ?: "").startsWith("TACTIX") }
            ?: all.firstOrNull { it.unused }
            ?: error("No free alarm slots on watch")
        slot.enabled = true
        slot.unused = false
        slot.hour = hour.coerceIn(0, 23)
        slot.minute = minute.coerceIn(0, 59)
        slot.repetition = AlarmModel.ALARM_ONCE.toInt()
        slot.title = label.take(20)
        DBHelper.store(slot)
        if (device.isInitialized) {
            GBApplication.deviceService(device).onSetAlarms(ArrayList(all))
        }
        val msg = String.format(Locale.US, "Watch alarm set %02d:%02d (%s)", slot.hour, slot.minute, slot.title)
        TactixStore.setLastWatchStatus(ctx, msg)
        msg
    }

    fun readLivePowerProfile(ctx: Context, device: GBDevice): TactixPowerProfile {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(device.address)
        val hrOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE, false)
        val spoOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE, false)
        val liftOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED, false)
        val notifOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE, false)
        val nvg = TactixStore.isNightVision(ctx)
        val stealth = TactixStore.isStealthMode(ctx)
        val sensorsKilled = TactixStore.isWatchSensorsKilled(ctx) || (!hrOn && !spoOn)
        val btOff = device.state == GBDevice.State.NOT_CONNECTED
        val gpsMode = WatchGpsMode.fromWire(TactixStore.getWatchGpsMode(ctx))
        return TactixPowerProfile(
            nvgMode = nvg,
            stealthMode = stealth,
            sensorsKilled = sensorsKilled,
            liftWakeOff = !liftOn || nvg || stealth,
            notificationsOff = !notifOn || stealth,
            btDisconnected = btOff,
            gpsMode = gpsMode,
        )
    }

    data class WatchSystemState(
        val opticalLedsOn: Boolean,
        val liftWakeOn: Boolean,
        val dndOn: Boolean,
        val notificationsOn: Boolean,
        val disconnectAlertOn: Boolean,
    )

    fun readWatchSystemState(ctx: Context, mac: String): WatchSystemState {
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val hrOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE, false)
        val spoOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE, false)
        val liftOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED, false)
        val dndMode = prefs.getString(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB, DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_OFF)
            ?: DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_OFF
        val notifOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE, false)
        val discOn = prefs.getBoolean(DeviceSettingsPreferenceConst.PREF_DISCONNECTNOTIF_NOSHED, false)
        return WatchSystemState(
            opticalLedsOn = hrOn || spoOn,
            liftWakeOn = liftOn,
            dndOn = dndMode != DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_OFF,
            notificationsOn = notifOn,
            disconnectAlertOn = discOn,
        )
    }

    fun applyWatchSystemSetting(
        ctx: Context,
        sp: HuaweiSupportProvider,
        key: String,
        enabled: Boolean,
    ): WatchSystemState {
        val mac = sp.device.address
        val prefs = GBApplication.getDeviceSpecificSharedPrefs(mac)
        val editor = prefs.edit()
        val changed = mutableListOf<String>()

        when (key) {
            "optical_leds" -> {
                if (!enabled) {
                    for (k in OPTICAL_BOOL_KEYS) {
                        if (prefs.getBoolean(k, false)) changed.add(k)
                        editor.putBoolean(k, false)
                    }
                    for (k in listOf(
                        DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE,
                        DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE,
                        HuaweiConstants.PREF_HUAWEI_TRUSLEEP,
                    )) {
                        if (k !in changed) changed.add(k)
                    }
                    TactixStore.setWatchSensorsKilled(ctx, true)
                } else {
                    editor.putBoolean(DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE, true)
                    editor.putBoolean(DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE, true)
                    changed.add(DeviceSettingsPreferenceConst.PREF_HEARTRATE_AUTOMATIC_ENABLE)
                    changed.add(DeviceSettingsPreferenceConst.PREF_SPO_AUTOMATIC_ENABLE)
                    TactixStore.setWatchSensorsKilled(ctx, false)
                }
                TactixStore.setLastWatchStatus(ctx, "Optical LEDs ${if (enabled) "ON" else "OFF"}")
            }
            "lift_wake" -> {
                editor.putBoolean(DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED, enabled)
                changed.add(DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED)
                if (!enabled) {
                    editor.putBoolean(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_LIFT_WRIST, false)
                    changed.add(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_LIFT_WRIST)
                }
                TactixStore.setLastWatchStatus(ctx, "Lift-to-Wake ${if (enabled) "ON" else "OFF"}")
            }
            "dnd" -> {
                editor.putString(
                    DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB,
                    if (enabled) "automatic" else DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_OFF,
                )
                changed.add(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB)
                TactixStore.setLastWatchStatus(ctx, "DND ${if (enabled) "ON" else "OFF"}")
            }
            "notifications" -> {
                editor.putBoolean(DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE, enabled)
                changed.add(DeviceSettingsPreferenceConst.PREF_NOTIFICATION_ENABLE)
                TactixStore.setLastWatchStatus(ctx, "Notifications ${if (enabled) "ON" else "OFF"}")
            }
            "disconnect_alert" -> {
                editor.putBoolean(DeviceSettingsPreferenceConst.PREF_DISCONNECTNOTIF_NOSHED, enabled)
                changed.add(DeviceSettingsPreferenceConst.PREF_DISCONNECTNOTIF_NOSHED)
                TactixStore.setLastWatchStatus(ctx, "Disconnect alert ${if (enabled) "ON" else "OFF"}")
            }
            else -> {
                LOG.warn("Unknown Tactix system setting key={}", key)
                return readWatchSystemState(ctx, mac)
            }
        }
        editor.apply()
        dispatchConfigs(sp, changed)
        HuaweiTactixRouter.pushWatchSystemState(ctx, sp)
        return readWatchSystemState(ctx, mac)
    }

    fun pushPhoneGpsAndTimeSummary(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ): String = pushPhoneGpsAndTime(ctx, sp, watchPkg, watchFp)
        .getOrElse { err ->
            val msg = err.message ?: "GPS+Time push failed"
            TactixStore.setLastWatchStatus(ctx, msg)
            msg
        }

    fun pushPhoneGpsAndTime(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ): Result<String> {
        var bestLoc: Location? = null
        var sourceTag = ""

        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null) {
                for (provider in listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER,
                )) {
                    val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
                    val valid = loc.latitude.isFinite() && loc.longitude.isFinite() &&
                        (abs(loc.latitude) > 0.0001 || abs(loc.longitude) > 0.0001)
                    if (!valid) continue
                    if (bestLoc == null || loc.time > bestLoc.time) {
                        bestLoc = loc
                        sourceTag = provider.uppercase(Locale.US)
                    }
                }
            }
        }

        if (bestLoc == null) {
            val cur = runCatching { CurrentPosition().lastKnownLocation }.getOrNull()
            if (cur != null && cur.latitude.isFinite() && cur.longitude.isFinite() &&
                (abs(cur.latitude) > 0.0001 || abs(cur.longitude) > 0.0001)
            ) {
                bestLoc = cur
                sourceTag = "PREFS"
            }
        }

        val lat: Double
        val lon: Double
        val alt: Double
        val acc: Float
        val fixTimeMs: Long
        if (bestLoc != null) {
            lat = bestLoc.latitude
            lon = bestLoc.longitude
            alt = if (bestLoc.hasAltitude()) bestLoc.altitude else 0.0
            acc = if (bestLoc.hasAccuracy()) bestLoc.accuracy else 0f
            fixTimeMs = if (bestLoc.time > 0L) bestLoc.time else System.currentTimeMillis()
        } else {
            val (centerLat, centerLon) = TactixStore.getLastCenter(ctx)
            if (!centerLat.isFinite() || !centerLon.isFinite() ||
                (abs(centerLat) <= 0.0001 && abs(centerLon) <= 0.0001)
            ) {
                return Result.failure(
                    IllegalStateException("No phone GPS fix available (grant Location permission or set coordinates in Map tab)"),
                )
            }
            lat = centerLat
            lon = centerLon
            alt = 0.0
            acc = 0f
            fixTimeMs = System.currentTimeMillis()
            sourceTag = "CENTER"
        }

        val timestampSec = (fixTimeMs / 1000L).toInt()
        if (sp.deviceState.supportsGpsAndTimeToDevice()) {
            runCatching {
                SendGpsAndTimeToDeviceRequest(sp, timestampSec, lat, lon).doPerform()
            }.onFailure { err ->
                LOG.warn("SendGpsAndTimeToDeviceRequest failed (continuing with P2P tactix_gps)", err)
            }
        }
        TactixStore.setLastCenter(ctx, lat, lon)
        HuaweiTactixRouter.pushPhoneGps(ctx, sp, lat, lon, alt, acc, sourceTag, watchPkg, watchFp)
        val msg = "GPS+Time pushed ($sourceTag: ${TactixGeoMath.toMgrs(lat, lon, 3)})"
        TactixStore.setLastWatchStatus(ctx, msg)
        return Result.success(msg)
    }

    fun executeKillSwitch(
        ctx: Context,
        sp: HuaweiSupportProvider?,
        wipeWatch: Boolean,
        wipePhone: Boolean,
    ): String {
        if (wipeWatch && sp != null) {
            HuaweiTactixRouter.sendWatchKillSwitch(ctx, sp)
        }
        val deleted = if (wipePhone) TactixStore.wipeAllTacticalData(ctx) else 0
        val summary = buildString {
            if (wipeWatch) append(if (sp != null) "Watch wipe sent" else "Watch offline (skip wipe)")
            if (wipeWatch && wipePhone) append(" · ")
            if (wipePhone) append("Phone wiped ($deleted files)")
        }.ifBlank { "No wipe selected" }
        TactixStore.setLastWatchStatus(ctx, summary)
        return summary
    }
}
