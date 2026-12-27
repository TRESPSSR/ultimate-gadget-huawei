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
        assertFalse(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"t":"hello"}""")))
        assertFalse(HuaweiTactixRouter.isTactixCommand(JSONObject("""{"cmd":"ping"}""")))
    }
}
