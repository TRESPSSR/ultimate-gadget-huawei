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

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.HuaweiTactixRouter
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TactixProtocolTest {

    @Test
    fun detectsTactixPrefixCommands() {
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_hello"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_tile_req","lat":45.0,"lon":6.0}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_wp_add","name":"Camp"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_cfg","nvg":1,"stealth":1,"gpsMode":"off"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_timer_set","sec":1800,"repeat":true}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_kill_switch"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_opsec","nvg":1}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_status","batt":82}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_wiped"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_gps","lat":50.45,"lon":30.52,"alt":180,"acc":12,"src":"GPS"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_gps_req"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_sys_set","key":"optical_leds","val":0}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_sys_req"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_sys_state","leds":0,"lift":0,"dnd":1,"notif":0}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_alarm_set","mins":30,"label":"TACTIX +30m"}""")))
        assertTrue(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"tactix_alarm_ok","ok":true,"msg":"Watch alarm set"}""")))
        assertFalse(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"hello"}""")))
        assertFalse(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"cmd":"ping"}""")))
    }
}
