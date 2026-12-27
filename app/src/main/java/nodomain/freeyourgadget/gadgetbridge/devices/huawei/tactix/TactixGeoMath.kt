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

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

data class TactixPoint(val lat: Double, val lon: Double, val ele: Double = 0.0)

data class TactixWaypoint(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val ele: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    val source: String = "phone",
)

data class TactixTrack(
    val id: String,
    val name: String,
    val points: List<TactixPoint>,
    val fileName: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val source: String = "phone",
)

data class LatLonBounds(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLon: Double get() = (minLon + maxLon) / 2.0
}

data class UtmCoord(
    val zone: Int,
    val band: Char,
    val easting: Double,
    val northing: Double,
    val hemisphere: Char,
) {
    fun format(): String = String.format(
        Locale.US,
        "%d%c %06d %07d",
        zone,
        band,
        easting.toInt().coerceAtLeast(0),
        northing.toInt().coerceAtLeast(0),
    )
}

/**
 * Pure Kotlin geospatial utilities for the Tactix & AlpineQuest bridge:
 * WGS84 <-> UTM/MGRS, Web Mercator slippy tiles, Haversine distance/bearing,
 * and GPX 1.1 / KML waypoint & track parsing and export.
 */
object TactixGeoMath {
    private const val EARTH_RADIUS_M = 6371008.8
    private const val WGS84_A = 6378137.0
    private const val WGS84_ECC_SQ = 0.00669438
    private const val K0 = 0.9996
    private const val LAT_BANDS = "CDEFGHJKLMNPQRSTUVWX"
    private const val SET_ORIGIN_COL = "AJSAJS"
    private const val SET_ORIGIN_ROW = "AFAFAF"
    private const val MGRS_COLS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val MGRS_ROWS = "ABCDEFGHJKLMNPQRSTUV"

    fun clampLat(lat: Double): Double = lat.coerceIn(-85.05112878, 85.05112878)

    fun wrapLon(lon: Double): Double {
        var x = lon
        while (x < -180.0) x += 360.0
        while (x >= 180.0) x -= 360.0
        return x
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dPhi = Math.toRadians(lat2 - lat1)
        val dLam = Math.toRadians(lon2 - lon1)
        val s1 = sin(dPhi / 2.0)
        val s2 = sin(dLam / 2.0)
        val a = (s1 * s1 + cos(phi1) * cos(phi2) * s2 * s2).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_M * c
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLam = Math.toRadians(lon2 - lon1)
        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun metersPerPixel(lat: Double, zoom: Int, tileSize: Int = 256): Double {
        val scale = (1 shl zoom.coerceIn(0, 22)).toDouble() * tileSize.toDouble()
        return 156543.03392804097 * cos(Math.toRadians(clampLat(lat))) * (256.0 / tileSize.toDouble()) /
            (1 shl zoom.coerceIn(0, 22)).toDouble()
            .takeIf { scale > 0 }!!
    }

    /** Returns fractional global pixel coordinates (px, py) at the given zoom and tile size. */
    fun latLonToGlobalPixel(lat: Double, lon: Double, zoom: Int, tileSize: Int = 256): Pair<Double, Double> {
        val n = (1L shl zoom.coerceIn(0, 22)).toDouble()
        val world = n * tileSize.toDouble()
        val x = (wrapLon(lon) + 180.0) / 360.0 * world
        val latRad = Math.toRadians(clampLat(lat))
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * world
        return x to y
    }

    fun globalPixelToLatLon(px: Double, py: Double, zoom: Int, tileSize: Int = 256): Pair<Double, Double> {
        val n = (1L shl zoom.coerceIn(0, 22)).toDouble()
        val world = n * tileSize.toDouble()
        val lon = wrapLon(px / world * 360.0 - 180.0)
        val latRad = atan(sinh(PI * (1.0 - 2.0 * py / world)))
        val lat = Math.toDegrees(latRad)
        return lat to lon
    }

    fun latLonToTileXY(lat: Double, lon: Double, zoom: Int): Pair<Int, Int> {
        val n = 1 shl zoom.coerceIn(0, 22)
        val (px, py) = latLonToGlobalPixel(lat, lon, zoom, 1)
        val tx = floor(px).toInt().coerceIn(0, n - 1)
        val ty = floor(py).toInt().coerceIn(0, n - 1)
        return tx to ty
    }

    fun toUtm(lat: Double, lon: Double): UtmCoord {
        val clampedLat = lat.coerceIn(-80.0, 84.0)
        val lonTemp = wrapLon(lon)
        val latRad = Math.toRadians(clampedLat)
        val lonRad = Math.toRadians(lonTemp)

        var zoneNumber = floor((lonTemp + 180.0) / 6.0).toInt() + 1
        if (clampedLat >= 56.0 && clampedLat < 64.0 && lonTemp >= 3.0 && lonTemp < 12.0) {
            zoneNumber = 32
        } else if (clampedLat >= 72.0 && clampedLat < 84.0) {
            zoneNumber = when {
                lonTemp >= 0.0 && lonTemp < 9.0 -> 31
                lonTemp >= 9.0 && lonTemp < 21.0 -> 33
                lonTemp >= 21.0 && lonTemp < 33.0 -> 35
                lonTemp >= 33.0 && lonTemp < 42.0 -> 37
                else -> zoneNumber
            }
        }

        val lonOrigin = (zoneNumber - 1) * 6 - 180 + 3
        val lonOriginRad = Math.toRadians(lonOrigin.toDouble())
        val eccPrimeSq = WGS84_ECC_SQ / (1.0 - WGS84_ECC_SQ)

        val nVal = WGS84_A / sqrt(1.0 - WGS84_ECC_SQ * sin(latRad) * sin(latRad))
        val tVal = tan(latRad) * tan(latRad)
        val cVal = eccPrimeSq * cos(latRad) * cos(latRad)
        val aVal = cos(latRad) * (lonRad - lonOriginRad)

        val mVal = WGS84_A * (
            (1.0 - WGS84_ECC_SQ / 4.0 - 3.0 * WGS84_ECC_SQ.pow(2) / 64.0 - 5.0 * WGS84_ECC_SQ.pow(3) / 256.0) * latRad -
                (3.0 * WGS84_ECC_SQ / 8.0 + 3.0 * WGS84_ECC_SQ.pow(2) / 32.0 + 45.0 * WGS84_ECC_SQ.pow(3) / 1024.0) * sin(2.0 * latRad) +
                (15.0 * WGS84_ECC_SQ.pow(2) / 256.0 + 45.0 * WGS84_ECC_SQ.pow(3) / 1024.0) * sin(4.0 * latRad) -
                (35.0 * WGS84_ECC_SQ.pow(3) / 3072.0) * sin(6.0 * latRad)
            )

        val easting = K0 * nVal * (
            aVal + (1.0 - tVal + cVal) * aVal.pow(3) / 6.0 +
                (5.0 - 18.0 * tVal + tVal * tVal + 72.0 * cVal - 58.0 * eccPrimeSq) * aVal.pow(5) / 120.0
            ) + 500000.0

        var northing = K0 * (
            mVal + nVal * tan(latRad) * (
                aVal * aVal / 2.0 +
                    (5.0 - tVal + 9.0 * cVal + 4.0 * cVal * cVal) * aVal.pow(4) / 24.0 +
                    (61.0 - 58.0 * tVal + tVal * tVal + 600.0 * cVal - 330.0 * eccPrimeSq) * aVal.pow(6) / 720.0
                )
            )
        if (clampedLat < 0.0) {
            northing += 10000000.0
        }

        val bandIdx = floor((clampedLat + 80.0) / 8.0).toInt().coerceIn(0, LAT_BANDS.length - 1)
        val band = LAT_BANDS[bandIdx]
        val hemi = if (clampedLat >= 0.0) 'N' else 'S'
        return UtmCoord(zoneNumber, band, easting, northing, hemi)
    }

    fun toMgrs(lat: Double, lon: Double, precision: Int = 5): String {
        val clampedLat = lat.coerceIn(-80.0, 84.0)
        val utm = toUtm(clampedLat, lon)
        val setIdx = (utm.zone - 1) % 6
        val colOrigin = MGRS_COLS.indexOf(SET_ORIGIN_COL[setIdx])
        val rowOrigin = MGRS_ROWS.indexOf(SET_ORIGIN_ROW[setIdx])

        val colIndex = (colOrigin + floor(utm.easting / 100000.0).toInt() - 1 + MGRS_COLS.length) % MGRS_COLS.length
        val rowSteps = floor((utm.northing % 2000000.0) / 100000.0).toInt()
        val rowIndex = (rowOrigin + rowSteps) % MGRS_ROWS.length

        val p = precision.coerceIn(1, 5)
        val eStr = String.format(Locale.US, "%05d", floor(utm.easting % 100000.0).toInt().coerceIn(0, 99999)).take(p)
        val nStr = String.format(Locale.US, "%05d", floor(utm.northing % 100000.0).toInt().coerceIn(0, 99999)).take(p)
        return String.format(
            Locale.US,
            "%02d%c %c%c %s %s",
            utm.zone,
            utm.band,
            MGRS_COLS[colIndex],
            MGRS_ROWS[rowIndex],
            eStr,
            nStr,
        )
    }

    /** Simplifies a polyline down to at most [maxPoints] keeping endpoints. */
    fun downsample(points: List<TactixPoint>, maxPoints: Int): List<TactixPoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val out = ArrayList<TactixPoint>(maxPoints)
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        for (i in 0 until maxPoints) {
            val idx = floor(i * step).toInt().coerceIn(0, points.lastIndex)
            out.add(points[idx])
        }
        out[out.lastIndex] = points.last()
        return out
    }

    fun formatDistance(meters: Double): String =
        if (meters >= 1000.0) String.format(Locale.US, "%.2f km", meters / 1000.0)
        else String.format(Locale.US, "%.0f m", abs(meters))

    /** Projects a coordinate from ([lat], [lon]) along [bearingDeg] by [distanceMeters] (spherical Earth). */
    fun projectPoint(lat: Double, lon: Double, bearingDeg: Double, distanceMeters: Double): Pair<Double, Double> {
        val delta = distanceMeters / EARTH_RADIUS_M
        val theta = Math.toRadians(bearingDeg)
        val phi1 = Math.toRadians(lat)
        val lam1 = Math.toRadians(lon)
        val sinPhi2 = (sin(phi1) * cos(delta) + cos(phi1) * sin(delta) * cos(theta)).coerceIn(-1.0, 1.0)
        val phi2 = kotlin.math.asin(sinPhi2)
        val y = sin(theta) * sin(delta) * cos(phi1)
        val x = cos(delta) - sin(phi1) * sinPhi2
        val lam2 = lam1 + atan2(y, x)
        return Math.toDegrees(phi2) to wrapLon(Math.toDegrees(lam2))
    }

    /** Converts degrees (0..360) to NATO 6400 mils. */
    fun degToMils(deg: Double): Int {
        val norm = ((deg % 360.0) + 360.0) % 360.0
        return Math.round(norm * 6400.0 / 360.0).toInt() % 6400
    }

    data class ParsedGeoFile(
        val waypoints: List<TactixWaypoint>,
        val tracks: List<TactixTrack>,
    )

    fun parseGpxOrKml(bytes: ByteArray, defaultName: String, source: String = "alpinequest"): ParsedGeoFile {
        val text = String(bytes, StandardCharsets.UTF_8)
        val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return if (trimmed.contains("<kml", ignoreCase = true)) {
            parseKml(ByteArrayInputStream(text.toByteArray(StandardCharsets.UTF_8)), defaultName, source)
        } else {
            parseGpx(ByteArrayInputStream(text.toByteArray(StandardCharsets.UTF_8)), defaultName, source)
        }
    }

    fun parseGpx(input: InputStream, defaultName: String, source: String = "alpinequest"): ParsedGeoFile {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(input, "UTF-8")

        val waypoints = mutableListOf<TactixWaypoint>()
        val tracks = mutableListOf<TactixTrack>()

        var inWpt = false
        var inTrk = false
        var inTrkPt = false
        var curLat = 0.0
        var curLon = 0.0
        var curEle = 0.0
        var curName = ""
        var curTag = ""
        var curTrkName = ""
        val curTrkPts = mutableListOf<TactixPoint>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US) ?: ""
                    curTag = tag
                    when (tag) {
                        "wpt" -> {
                            inWpt = true
                            curLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                            curLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                            curEle = 0.0
                            curName = ""
                        }
                        "trk" -> {
                            inTrk = true
                            curTrkName = ""
                            curTrkPts.clear()
                        }
                        "trkpt", "rtept" -> {
                            inTrkPt = true
                            curLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                            curLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                            curEle = 0.0
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val txt = parser.text?.trim().orEmpty()
                    if (txt.isNotEmpty()) {
                        when {
                            inWpt && curTag == "ele" -> curEle = txt.toDoubleOrNull() ?: curEle
                            inWpt && curTag == "name" -> curName = txt
                            inTrkPt && curTag == "ele" -> curEle = txt.toDoubleOrNull() ?: curEle
                            inTrk && !inTrkPt && curTag == "name" -> curTrkName = txt
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US) ?: ""
                    when (tag) {
                        "wpt" -> {
                            if (inWpt) {
                                val nm = curName.ifBlank { "WP-${waypoints.size + 1}" }
                                waypoints += TactixWaypoint(
                                    id = "wp_${System.nanoTime()}_${waypoints.size}",
                                    name = nm.take(48),
                                    lat = curLat,
                                    lon = curLon,
                                    ele = curEle,
                                    source = source,
                                )
                            }
                            inWpt = false
                        }
                        "trkpt", "rtept" -> {
                            if (inTrkPt) {
                                curTrkPts += TactixPoint(curLat, curLon, curEle)
                            }
                            inTrkPt = false
                        }
                        "trk" -> {
                            if (inTrk && curTrkPts.isNotEmpty()) {
                                val nm = curTrkName.ifBlank { defaultName }
                                val safe = nm.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "track" }
                                tracks += TactixTrack(
                                    id = "trk_${System.nanoTime()}_${tracks.size}",
                                    name = nm.take(64),
                                    points = curTrkPts.toList(),
                                    fileName = "${safe}.gpx",
                                    source = source,
                                )
                            }
                            inTrk = false
                        }
                    }
                    curTag = ""
                }
            }
            event = parser.next()
        }
        return ParsedGeoFile(waypoints, tracks)
    }

    fun parseKml(input: InputStream, defaultName: String, source: String = "alpinequest"): ParsedGeoFile {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(input, "UTF-8")

        val waypoints = mutableListOf<TactixWaypoint>()
        val tracks = mutableListOf<TactixTrack>()

        var inPlacemark = false
        var inPoint = false
        var inLineString = false
        var curName = ""
        var curTag = ""
        val coordsBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US) ?: ""
                    curTag = tag
                    when (tag) {
                        "placemark" -> {
                            inPlacemark = true
                            curName = ""
                            coordsBuf.setLength(0)
                        }
                        "point" -> {
                            inPoint = true
                            coordsBuf.setLength(0)
                        }
                        "linestring" -> {
                            inLineString = true
                            coordsBuf.setLength(0)
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val txt = parser.text.orEmpty()
                    if (inPlacemark && curTag == "name" && txt.isNotBlank()) {
                        curName = txt.trim()
                    } else if ((inPoint || inLineString) && curTag == "coordinates") {
                        coordsBuf.append(txt)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US) ?: ""
                    when (tag) {
                        "point" -> {
                            val pts = parseKmlCoords(coordsBuf.toString())
                            if (pts.isNotEmpty()) {
                                val p = pts.first()
                                waypoints += TactixWaypoint(
                                    id = "wp_${System.nanoTime()}_${waypoints.size}",
                                    name = curName.ifBlank { "WP-${waypoints.size + 1}" }.take(48),
                                    lat = p.lat,
                                    lon = p.lon,
                                    ele = p.ele,
                                    source = source,
                                )
                            }
                            inPoint = false
                        }
                        "linestring" -> {
                            val pts = parseKmlCoords(coordsBuf.toString())
                            if (pts.isNotEmpty()) {
                                val nm = curName.ifBlank { defaultName }
                                val safe = nm.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "track" }
                                tracks += TactixTrack(
                                    id = "trk_${System.nanoTime()}_${tracks.size}",
                                    name = nm.take(64),
                                    points = pts,
                                    fileName = "${safe}.gpx",
                                    source = source,
                                )
                            }
                            inLineString = false
                        }
                        "placemark" -> inPlacemark = false
                    }
                    curTag = ""
                }
            }
            event = parser.next()
        }
        return ParsedGeoFile(waypoints, tracks)
    }

    private fun parseKmlCoords(raw: String): List<TactixPoint> =
        raw.trim().split(Regex("\\s+")).mapNotNull { token ->
            val parts = token.split(',')
            if (parts.size < 2) return@mapNotNull null
            val lon = parts[0].toDoubleOrNull() ?: return@mapNotNull null
            val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val ele = parts.getOrNull(2)?.toDoubleOrNull() ?: 0.0
            TactixPoint(lat, lon, ele)
        }

    fun exportGpx(name: String, waypoints: List<TactixWaypoint> = emptyList(), tracks: List<TactixTrack> = emptyList()): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"UltimateGadget-Tactix\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <metadata><name>").append(escapeXml(name)).append("</name></metadata>\n")
        for (wp in waypoints) {
            sb.append(
                String.format(
                    Locale.US,
                    "  <wpt lat=\"%.7f\" lon=\"%.7f\">\n",
                    wp.lat,
                    wp.lon,
                ),
            )
            sb.append(String.format(Locale.US, "    <ele>%.1f</ele>\n", wp.ele))
            sb.append("    <time>").append(iso.format(Date(wp.createdAt))).append("</time>\n")
            sb.append("    <name>").append(escapeXml(wp.name)).append("</name>\n")
            sb.append("  </wpt>\n")
        }
        for (trk in tracks) {
            sb.append("  <trk>\n")
            sb.append("    <name>").append(escapeXml(trk.name)).append("</name>\n")
            sb.append("    <trkseg>\n")
            for (pt in trk.points) {
                sb.append(
                    String.format(
                        Locale.US,
                        "      <trkpt lat=\"%.7f\" lon=\"%.7f\"><ele>%.1f</ele></trkpt>\n",
                        pt.lat,
                        pt.lon,
                        pt.ele,
                    ),
                )
            }
            sb.append("    </trkseg>\n")
            sb.append("  </trk>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
