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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei;

import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.packets.DeviceConfig;

public class HuaweiDeveloperUdidTest {

    @Test
    public void testComputeDeveloperUdidMatchesSha256UppercaseNoColons() throws Exception {
        String serial = "ABC123456789";
        String macWithColons = "AA:BB:CC:DD:EE:FF";
        String macNoColons = "AABBCCDDEEFF";

        String actual = HuaweiState.computeDeveloperUdid(serial, macWithColons);
        String fromNoColons = HuaweiState.computeDeveloperUdid(serial, macNoColons);

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest((serial + macNoColons).getBytes(StandardCharsets.UTF_8));
        StringBuilder expected = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            expected.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
        }

        Assert.assertEquals(expected.toString(), actual);
        Assert.assertEquals(expected.toString(), fromNoColons);
        Assert.assertEquals(64, actual.length());
    }

    @Test
    public void testComputeDeveloperUdidRejectsBlankInputs() {
        Assert.assertNull(HuaweiState.computeDeveloperUdid(null, "AA:BB:CC:DD:EE:FF"));
        Assert.assertNull(HuaweiState.computeDeveloperUdid("SN123", null));
        Assert.assertNull(HuaweiState.computeDeveloperUdid("   ", "AA:BB:CC:DD:EE:FF"));
        Assert.assertNull(HuaweiState.computeDeveloperUdid("SN123", "   "));
    }

    @Test
    public void testSecurityNegotiationParsesUdidAndMacTags() throws Exception {
        String fakeUdid = "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF";
        byte[] macWithNul = "AA:BB:CC:11:22:33\0".getBytes(StandardCharsets.US_ASCII);

        HuaweiTLV tlv = new HuaweiTLV()
                .put(0x02, (byte) 0x01)
                .put(0x05, fakeUdid.getBytes(StandardCharsets.US_ASCII))
                .put(0x09, macWithNul);

        DeviceConfig.SecurityNegotiation.Response resp =
                new DeviceConfig.SecurityNegotiation.Response(new HuaweiPacket.ParamsProvider());
        resp.setTlv(tlv);
        resp.parseTlv();

        Assert.assertEquals(fakeUdid, resp.watchUdid);
        Assert.assertEquals("AA:BB:CC:11:22:33", resp.negotiationMac);
    }
}
