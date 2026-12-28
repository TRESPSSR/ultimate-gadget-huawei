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

import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiAppManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p.HuaweiP2PCustomAppBridge;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p.HuaweiP2PDevAssistApp;

public class HuaweiP2PCustomAppBridgeTest {

    @Test
    public void testAckCodeClassificationAndDescriptions() {
        Assert.assertTrue(HuaweiP2PCustomAppBridge.isSuccessAck(0xCD));
        Assert.assertTrue(HuaweiP2PCustomAppBridge.isSuccessAck(0xCF));
        Assert.assertTrue(HuaweiP2PCustomAppBridge.isSuccessAck(0xD1));
        Assert.assertTrue(HuaweiP2PCustomAppBridge.isSuccessAck(0));
        Assert.assertFalse(HuaweiP2PCustomAppBridge.isSuccessAck(0xCE));
        Assert.assertFalse(HuaweiP2PCustomAppBridge.isSuccessAck(0xFF));

        Assert.assertTrue(HuaweiP2PCustomAppBridge.describeAckCode(0xCD).contains("0xCD"));
        Assert.assertTrue(HuaweiP2PCustomAppBridge.describeAckCode(0xCF).contains("0xCF"));
        Assert.assertTrue(HuaweiP2PCustomAppBridge.describeAckCode(0xCE).toLowerCase().contains("mismatch"));
    }

    @Test
    public void testSanitizeFileNameBlocksTraversalAndSeparators() {
        Assert.assertEquals("hello.bin", HuaweiP2PCustomAppBridge.sanitizeFileName("/tmp/dir/hello.bin"));
        Assert.assertEquals("data.json", HuaweiP2PCustomAppBridge.sanitizeFileName("C:\\temp\\data.json"));
        Assert.assertEquals("evil.bin", HuaweiP2PCustomAppBridge.sanitizeFileName("../evil.bin"));
        Assert.assertEquals("_evil.bin", HuaweiP2PCustomAppBridge.sanitizeFileName("..evil.bin"));
        Assert.assertEquals("file.bin", HuaweiP2PCustomAppBridge.sanitizeFileName(null));
        Assert.assertEquals("file.bin", HuaweiP2PCustomAppBridge.sanitizeFileName("   "));
        Assert.assertEquals("my_file_1.bin", HuaweiP2PCustomAppBridge.sanitizeFileName("my file:1.bin"));
    }

    @Test
    public void testInstallFailureHintSplitsAtFiftyPercent() {
        String low = HuaweiAppManager.buildInstallFailureHint(15);
        Assert.assertTrue(low.toLowerCase().contains("signature"));
        Assert.assertTrue(low.contains("15%"));

        String high = HuaweiAppManager.buildInstallFailureHint(80);
        Assert.assertTrue(high.toLowerCase().contains("version.code"));
        Assert.assertTrue(high.contains("80%"));

        String unknown = HuaweiAppManager.buildInstallFailureHint(-1);
        Assert.assertTrue(unknown.contains("103"));
    }

    @Test
    public void testDescribeDevEcoErrorCodes() {
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(23).toLowerCase().contains("signature"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(27).toLowerCase().contains("permission"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(28).toLowerCase().contains("downgrade"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(40).toLowerCase().contains("config"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(46).toLowerCase().contains("usedscene"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(47).toLowerCase().contains("profile"));
        Assert.assertTrue(HuaweiP2PDevAssistApp.describeDevEcoError(103).contains("103"));
        Assert.assertEquals("", HuaweiP2PDevAssistApp.describeDevEcoError(999));
    }
}
