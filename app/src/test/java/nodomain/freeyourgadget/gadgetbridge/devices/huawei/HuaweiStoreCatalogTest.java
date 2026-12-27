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
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiStoreCatalog;

public class HuaweiStoreCatalogTest {

    @Test
    public void testResolveUrl() {
        Assert.assertEquals(
                "https://example.org/store/apps/demo.bin",
                HuaweiStoreCatalog.resolveUrl("https://example.org/store/index.json", "apps/demo.bin")
        );
        Assert.assertEquals(
                "https://cdn.example.org/demo.bin",
                HuaweiStoreCatalog.resolveUrl("https://example.org/store/index.json", "https://cdn.example.org/demo.bin")
        );
        Assert.assertEquals(
                "file:///sdcard/store/demo.bin",
                HuaweiStoreCatalog.resolveUrl("file:///sdcard/store/index.json", "demo.bin")
        );
        Assert.assertEquals(
                "content://authority/item",
                HuaweiStoreCatalog.resolveUrl("https://example.org/index.json", "content://authority/item")
        );
    }

    @Test
    public void testParseCatalogJsonSkipsIncompleteEntries() throws Exception {
        String json = "{"
                + "\"apps\":["
                + "  {\"package\":\"com.example.one\",\"name\":\"One\",\"versionName\":\"1.0.0\",\"versionCode\":1,\"size\":1234,\"sha256\":\"ABCD\",\"description\":\"First app\",\"download\":\"apps/one.bin\"},"
                + "  {\"package\":\"\",\"download\":\"apps/bad.bin\"},"
                + "  {\"package\":\"com.example.nodl\"}"
                + "]}";
        List<HuaweiStoreCatalog.HuaweiStoreApp> apps = HuaweiStoreCatalog.parseCatalogJson(json, "https://example.org/store/index.json");
        Assert.assertEquals(1, apps.size());
        HuaweiStoreCatalog.HuaweiStoreApp app = apps.get(0);
        Assert.assertEquals("com.example.one", app.getPackageName());
        Assert.assertEquals("One", app.getName());
        Assert.assertEquals("1.0.0", app.getVersionName());
        Assert.assertEquals(1, app.getVersionCode());
        Assert.assertEquals(1234L, app.getSize());
        Assert.assertEquals("abcd", app.getSha256());
        Assert.assertEquals("First app", app.getDescription());
        Assert.assertEquals("https://example.org/store/apps/one.bin", app.getDownloadUrl());
    }

    @Test
    public void testSha256HexKnownVector() {
        Assert.assertEquals(
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                HuaweiStoreCatalog.sha256Hex("hello".getBytes(StandardCharsets.UTF_8))
        );
    }
}
