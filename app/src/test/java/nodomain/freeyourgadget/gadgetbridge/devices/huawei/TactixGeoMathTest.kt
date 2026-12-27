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

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixGeoMath
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixPoint
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixTrack
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixWaypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TactixGeoMathTest {

    @Test
    fun mgrsAndUtmProduceExpectedZoneAndGrid() {
        val mgrs = TactixGeoMath.toMgrs(40.7128, -74.0060, 4)
        assertTrue("Expected 18T grid, got $mgrs", mgrs.startsWith("18T WL "))
        val utm = TactixGeoMath.toUtm(40.7128, -74.0060)
        assertEquals(18, utm.zone)
        assertEquals('T', utm.band)
        assertEquals('N', utm.hemisphere)
    }

    @Test
    fun distanceAndBearingAreAccurate() {
        val d = TactixGeoMath.distanceMeters(0.0, 0.0, 0.0, 1.0)
        assertEquals(111195.0, d, 250.0)
        val bEast = TactixGeoMath.bearingDegrees(0.0, 0.0, 0.0, 1.0)
        assertEquals(90.0, bEast, 0.5)
        val bNorth = TactixGeoMath.bearingDegrees(0.0, 0.0, 1.0, 0.0)
        assertEquals(0.0, bNorth, 0.5)
    }

    @Test
    fun slippyTileRoundTripMatches() {
        val (px, py) = TactixGeoMath.latLonToGlobalPixel(51.5074, -0.1278, 12, 256)
        val (lat, lon) = TactixGeoMath.globalPixelToLatLon(px, py, 12, 256)
        assertEquals(51.5074, lat, 1e-4)
        assertEquals(-0.1278, lon, 1e-4)
    }

    @Test
    fun exportGpxIncludesWaypointsAndTracks() {
        val wp = TactixWaypoint("1", "Camp Alpha", 45.1234, 6.7890, 2100.0, 1_700_000_000_000L, "watch")
        val trk = TactixTrack(
            "t1",
            "Ridge Loop",
            listOf(TactixPoint(45.1, 6.7, 2000.0), TactixPoint(45.2, 6.8, 2200.0)),
            "ridge.gpx",
        )
        val xml = TactixGeoMath.exportGpx("Test", listOf(wp), listOf(trk))
        assertTrue(xml.contains("<wpt lat=\"45.1234000\" lon=\"6.7890000\">"))
        assertTrue(xml.contains("<name>Camp Alpha</name>"))
        assertTrue(xml.contains("<trkpt lat=\"45.1000000\" lon=\"6.7000000\">"))
        assertTrue(xml.contains("<name>Ridge Loop</name>"))
    }

    @Test
    fun projectPointAndMilsConversionWorkForDeadReckoning() {
        val (lat2, lon2) = TactixGeoMath.projectPoint(49.0, 32.0, 0.0, 1000.0)
        val dist = TactixGeoMath.distanceMeters(49.0, 32.0, lat2, lon2)
        val brg = TactixGeoMath.bearingDegrees(49.0, 32.0, lat2, lon2)
        assertEquals(1000.0, dist, 2.0)
        assertEquals(0.0, brg, 0.5)

        val (latE, lonE) = TactixGeoMath.projectPoint(49.0, 32.0, 90.0, 200.0)
        assertEquals(200.0, TactixGeoMath.distanceMeters(49.0, 32.0, latE, lonE), 1.0)
        assertEquals(90.0, TactixGeoMath.bearingDegrees(49.0, 32.0, latE, lonE), 0.5)

        assertEquals(0, TactixGeoMath.degToMils(0.0))
        assertEquals(1600, TactixGeoMath.degToMils(90.0))
        assertEquals(3200, TactixGeoMath.degToMils(180.0))
        assertEquals(4800, TactixGeoMath.degToMils(270.0))
        assertEquals(0, TactixGeoMath.degToMils(360.0))
    }
}
