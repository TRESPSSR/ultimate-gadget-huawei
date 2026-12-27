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

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.AqmTileSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class TactixAqmReaderTest {

    @Test
    fun readsFlatpack1HeaderAndTileBlob() {
        val headerText = "name=Test Alpine Map\n".toByteArray(StandardCharsets.UTF_8)
        val levelText = "id=10\nxtsize=256\nytsize=256\nxtmin=512\nxtmax=512\nytmin=400\nytmax=400\n"
            .toByteArray(StandardCharsets.UTF_8)
        val fakeJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22, 0x33)

        val entries = listOf(
            "V2HEADER" to headerText,
            "V2LEVEL" to levelText,
            "@LEVEL" to ByteArray(0),
            "512_400" to fakeJpg,
            "#END" to ByteArray(0),
        )

        val dataSection = ByteArrayOutputStream()
        val offsets = LongArray(entries.size)
        for ((i, pair) in entries.withIndex()) {
            offsets[i] = dataSection.size().toLong()
            dataSection.write(pair.second.size.toString().toByteArray(StandardCharsets.US_ASCII))
            dataSection.write(0)
            dataSection.write(pair.second)
        }

        val dir = ByteArrayOutputStream()
        dir.write(entries.size.toString().toByteArray(StandardCharsets.US_ASCII))
        dir.write(0)
        for ((i, pair) in entries.withIndex()) {
            dir.write(pair.first.toByteArray(StandardCharsets.UTF_8))
            dir.write(0)
            dir.write(offsets[i].toString().toByteArray(StandardCharsets.US_ASCII))
            dir.write(0)
        }
        val dirBytes = dir.toByteArray()

        val out = ByteArrayOutputStream()
        out.write("FLATPACK1".toByteArray(StandardCharsets.US_ASCII))
        out.write(dirBytes.size.toString().toByteArray(StandardCharsets.US_ASCII))
        out.write(0)
        out.write(dirBytes)
        out.write(dataSection.toByteArray())

        val tmp = File.createTempFile("tactix_test_", ".aqm")
        try {
            tmp.writeBytes(out.toByteArray())
            AqmTileSource(tmp).use { src ->
                assertEquals("Test Alpine Map", src.name)
                assertEquals(listOf(10), src.availableZooms())
                assertEquals(256, src.tileSizeForZoom(10))
                assertNotNull(src.bounds())
                // Standard TMS inverse: osmY = (1 << 10) - 1 - 400 = 623
                val tile = src.getTileBytes(10, 512, 623)
                assertArrayEquals(fakeJpg, tile)
            }
        } finally {
            tmp.delete()
        }
    }
}
