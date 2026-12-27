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

import java.util.Locale
import kotlin.math.roundToInt

enum class WatchGpsMode(val wireValue: String, val label: String) {
    OFF("off", "GPS Off"),
    ONE_SHOT("oneshot", "1-Fix Manual"),
    CONTINUOUS("cont", "Cont. GPS"),
    ;

    companion object {
        fun fromWire(raw: String?): WatchGpsMode = when (raw?.trim()?.lowercase(Locale.US)) {
            "off" -> OFF
            "cont", "continuous" -> CONTINUOUS
            else -> ONE_SHOT
        }
    }
}

data class TactixPowerProfile(
    val nvgMode: Boolean,
    val stealthMode: Boolean,
    val sensorsKilled: Boolean,
    val liftWakeOff: Boolean,
    val notificationsOff: Boolean,
    val btDisconnected: Boolean,
    val gpsMode: WatchGpsMode,
    val torchLevel: Int = 0,
)

data class TactixBatteryEstimate(
    val batteryPct: Int,
    val drawMa: Double,
    val hoursRemaining: Double,
    val daysRemaining: Double,
    val formatted: String,
)

/**
 * Deterministic battery-life model calibrated to the Huawei Watch GT 5 Pro (524 mAh AMOLED).
 * Matches `watch-sdk/tactix-suite/entry/src/main/js/default/common/battery.js` identically.
 */
object TactixBatteryEstimator {
    const val CAPACITY_MAH = 524.0
    const val BASE_IDLE_MA = 1.5
    const val OPTICAL_SENSORS_MA = 1.2
    const val BT_NORMAL_MA = 0.8
    const val BT_STEALTH_MA = 0.1
    const val LIFT_WAKE_MA = 0.6
    const val GPS_OFF_MA = 0.0
    const val GPS_ONESHOT_MA = 1.8
    const val GPS_CONT_MA = 15.0
    const val SCREEN_DAY_MA = 1.0
    const val SCREEN_NVG_MA = 0.35
    val TORCH_DRAW_MA = doubleArrayOf(0.0, 15.0, 35.0, 75.0, 110.0)

    fun estimate(batteryPct: Int, profile: TactixPowerProfile): TactixBatteryEstimate {
        val clampedPct = batteryPct.coerceIn(0, 100)
        var draw = BASE_IDLE_MA
        if (!profile.sensorsKilled && !profile.nvgMode && !profile.stealthMode) {
            draw += OPTICAL_SENSORS_MA
        }
        draw += when {
            profile.btDisconnected -> 0.0
            profile.stealthMode || profile.notificationsOff -> BT_STEALTH_MA
            else -> BT_NORMAL_MA
        }
        if (!profile.liftWakeOff && !profile.nvgMode && !profile.stealthMode) {
            draw += LIFT_WAKE_MA
        }
        draw += when (profile.gpsMode) {
            WatchGpsMode.OFF -> GPS_OFF_MA
            WatchGpsMode.ONE_SHOT -> GPS_ONESHOT_MA
            WatchGpsMode.CONTINUOUS -> GPS_CONT_MA
        }
        draw += if (profile.nvgMode) SCREEN_NVG_MA else SCREEN_DAY_MA
        val torchIdx = profile.torchLevel.coerceIn(0, TORCH_DRAW_MA.lastIndex)
        draw += TORCH_DRAW_MA[torchIdx]

        val remainingMah = CAPACITY_MAH * (clampedPct / 100.0)
        val hours = if (draw > 0.0) remainingMah / draw else 0.0
        val days = hours / 24.0
        val suffix = if (torchIdx > 0) " (torch)" else ""
        val formatted = formatDuration(hours) + suffix
        return TactixBatteryEstimate(
            batteryPct = clampedPct,
            drawMa = (draw * 10.0).roundToInt() / 10.0,
            hoursRemaining = (hours * 10.0).roundToInt() / 10.0,
            daysRemaining = (days * 10.0).roundToInt() / 10.0,
            formatted = formatted,
        )
    }

    fun formatDuration(hours: Double): String = when {
        hours <= 0.0 || !hours.isFinite() -> "0h"
        hours >= 48.0 -> String.format(Locale.US, "~%.1fd", hours / 24.0)
        hours >= 10.0 -> String.format(Locale.US, "~%.0fh", hours)
        else -> String.format(Locale.US, "~%.1fh", hours)
    }

    fun comparePresets(batteryPct: Int): List<Pair<String, TactixBatteryEstimate>> = listOf(
        "Smartwatch Default" to estimate(
            batteryPct,
            TactixPowerProfile(
                nvgMode = false,
                stealthMode = false,
                sensorsKilled = false,
                liftWakeOff = false,
                notificationsOff = false,
                btDisconnected = false,
                gpsMode = WatchGpsMode.ONE_SHOT,
            ),
        ),
        "NVG Field (LEDs Off, 1-Fix)" to estimate(
            batteryPct,
            TactixPowerProfile(
                nvgMode = true,
                stealthMode = false,
                sensorsKilled = true,
                liftWakeOff = true,
                notificationsOff = false,
                btDisconnected = false,
                gpsMode = WatchGpsMode.ONE_SHOT,
            ),
        ),
        "Stealth Max-Endurance (BT+GPS Off)" to estimate(
            batteryPct,
            TactixPowerProfile(
                nvgMode = true,
                stealthMode = true,
                sensorsKilled = true,
                liftWakeOff = true,
                notificationsOff = true,
                btDisconnected = true,
                gpsMode = WatchGpsMode.OFF,
            ),
        ),
        "Continuous GPS Patrol" to estimate(
            batteryPct,
            TactixPowerProfile(
                nvgMode = true,
                stealthMode = false,
                sensorsKilled = true,
                liftWakeOff = true,
                notificationsOff = true,
                btDisconnected = false,
                gpsMode = WatchGpsMode.CONTINUOUS,
            ),
        ),
    )
}
