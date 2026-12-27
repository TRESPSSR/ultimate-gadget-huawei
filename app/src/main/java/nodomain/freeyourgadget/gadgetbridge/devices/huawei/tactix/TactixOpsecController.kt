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

import android.content.Context
import android.os.Handler
import android.os.Looper
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiConstants
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.Alarm as AlarmModel
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider
import org.json.JSONObject
import org.slf4j.LoggerFactory
import java.util.Locale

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
