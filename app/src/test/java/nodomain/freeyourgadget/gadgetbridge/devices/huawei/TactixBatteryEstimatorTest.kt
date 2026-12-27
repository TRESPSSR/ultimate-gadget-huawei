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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixBatteryEstimator
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixPowerProfile
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.WatchGpsMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TactixBatteryEstimatorTest {

    @Test
    fun stealthOutlastsNvgWhichOutlastsDefaultWhichOutlastsContinuousGps() {
        val presets = TactixBatteryEstimator.comparePresets(100).toMap()
        val def = presets.getValue("Smartwatch Default")
        val nvg = presets.getValue("NVG Field (LEDs Off, 1-Fix)")
        val stealth = presets.getValue("Stealth Max-Endurance (BT+GPS Off)")
        val contGps = presets.getValue("Continuous GPS Patrol")

        assertTrue("Stealth (${stealth.hoursRemaining}h) should beat NVG (${nvg.hoursRemaining}h)", stealth.hoursRemaining > nvg.hoursRemaining)
        assertTrue("NVG (${nvg.hoursRemaining}h) should beat Default (${def.hoursRemaining}h)", nvg.hoursRemaining > def.hoursRemaining)
        assertTrue("Default (${def.hoursRemaining}h) should beat Cont GPS (${contGps.hoursRemaining}h)", def.hoursRemaining > contGps.hoursRemaining)
        assertTrue("Stealth should last > 10 days on 524mAh", stealth.daysRemaining > 10.0)
        assertTrue("Continuous GPS should drain significantly faster (< 40h)", contGps.hoursRemaining < 40.0)
    }

    @Test
    fun torchDrawIncreasesCurrentAndLowersRuntime() {
        val base = TactixPowerProfile(
            nvgMode = true,
            stealthMode = false,
            sensorsKilled = true,
            liftWakeOff = true,
            notificationsOff = true,
            btDisconnected = false,
            gpsMode = WatchGpsMode.OFF,
            torchLevel = 0,
        )
        val off = TactixBatteryEstimator.estimate(100, base)
        val maxTorch = TactixBatteryEstimator.estimate(100, base.copy(torchLevel = 4))
        assertTrue("Max torch (${maxTorch.drawMa}mA) > off (${off.drawMa}mA)", maxTorch.drawMa > off.drawMa + 100.0)
        assertTrue(maxTorch.formatted.contains("torch"))
        assertTrue(maxTorch.hoursRemaining < 6.0)
    }

    @Test
    fun clampsZeroAndOverflowBatteryPercent() {
        val profile = TactixPowerProfile(
            nvgMode = false,
            stealthMode = false,
            sensorsKilled = false,
            liftWakeOff = false,
            notificationsOff = false,
            btDisconnected = false,
            gpsMode = WatchGpsMode.OFF,
        )
        val zero = TactixBatteryEstimator.estimate(-15, profile)
        assertEquals(0, zero.batteryPct)
        assertEquals(0.0, zero.hoursRemaining, 1e-6)
        assertEquals("0h", zero.formatted)

        val full = TactixBatteryEstimator.estimate(150, profile)
        assertEquals(100, full.batteryPct)
        assertTrue(full.hoursRemaining > 0.0)
    }
}
