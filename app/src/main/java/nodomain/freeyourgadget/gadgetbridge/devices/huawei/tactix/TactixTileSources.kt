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

import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class TactixMapFormat { AQM, MBTILES, SQLITEDB }

interface TactixTileSource : Closeable {
    val file: File
    val name: String
    val format: TactixMapFormat
    fun availableZooms(): List<Int>
    fun bounds(): LatLonBounds?
    fun tileSizeForZoom(zoom: Int): Int
    fun getTileBytes(zoom: Int, osmX: Int, osmY: Int): ByteArray?
}

object TactixTileSourceFactory {
    fun open(file: File): TactixTileSource {
        val lower = file.name.lowercase(Locale.US)
        return when {
            lower.endsWith(".aqm") -> AqmTileSource(file)
            lower.endsWith(".mbtiles") -> MbTilesTileSource(file)
            lower.endsWith(".sqlitedb") -> SqliteDbTileSource(file)
            isFlatPack1(file) -> AqmTileSource(file)
            else -> MbTilesTileSource(file)
        }
    }

    private fun isFlatPack1(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(9)
            raf.readFully(magic)
            String(magic, StandardCharsets.US_ASCII) == "FLATPACK1"
        }
    }.getOrDefault(false)
}

/**
 * Pure Kotlin reader for AlpineQuest `.aqm` (FLATPACK1) offline raster map archives.
 * Streams individual tile blobs via RandomAccessFile so large regional maps never load into RAM.
 */
class AqmTileSource(override val file: File) : TactixTileSource {
    override val format: TactixMapFormat = TactixMapFormat.AQM
    override val name: String

    private data class LevelIndex(
        val zoom: Int,
        val tileSize: Int,
        val tiles: MutableMap<Long, Long> = HashMap(),
    )

    private val raf = RandomAccessFile(file, "r")
    private val levels = LinkedHashMap<Int, LevelIndex>()
    private val mapBounds: LatLonBounds?

    init {
        val magic = ByteArray(9)
        raf.readFully(magic)
        val magicStr = String(magic, StandardCharsets.US_ASCII)
        require(magicStr == "FLATPACK1") { "Invalid AQM magic: $magicStr" }

        // hdrSize (unused directly) followed by numFiles as null-terminated ASCII decimals.
        readAsciiSize()
        val numFiles = readAsciiSize().toInt()
        require(numFiles in 1..20_000_000) { "Invalid AQM entry count: $numFiles" }

        val entryNames = ArrayList<String>(numFiles)
        val entryOffsets = LongArray(numFiles)
        for (i in 0 until numFiles) {
            entryNames.add(readNullString())
            entryOffsets[i] = readAsciiSize()
        }

        val dataStart = raf.filePointer
        var parsedName = file.nameWithoutExtension
        val levelOrder = mutableListOf<LevelIndex>()
        var levelStartIdx = -1
        var computedBounds: LatLonBounds? = null

        for (i in 0 until numFiles) {
            when (entryNames[i]) {
                "V2HEADER" -> {
                    val text = String(readBlob(dataStart + entryOffsets[i]), StandardCharsets.UTF_8)
                    val kv = parseKv(text)
                    kv["name"]?.takeIf { it.isNotBlank() }?.let { parsedName = it }
                }
                "V2LEVEL" -> {
                    val text = String(readBlob(dataStart + entryOffsets[i]), StandardCharsets.UTF_8)
                    val kv = parseKv(text)
                    val zoom = kv["id"]?.toIntOrNull() ?: continue
                    val xtsize = kv["xtsize"]?.toIntOrNull() ?: 256
                    val xtmin = kv["xtmin"]?.toIntOrNull() ?: 0
                    val xtmax = kv["xtmax"]?.toIntOrNull() ?: 0
                    val ytmin = kv["ytmin"]?.toIntOrNull() ?: 0
                    val ytmax = kv["ytmax"]?.toIntOrNull() ?: 0
                    val idx = LevelIndex(zoom = zoom, tileSize = xtsize.coerceIn(64, 1024))
                    levelOrder.add(idx)
                    levels[zoom] = idx
                    if (computedBounds == null && zoom >= 0) {
                        val maxT = (1 shl zoom.coerceIn(0, 22))
                        val osmMinY = (maxT - 1 - ytmax).coerceIn(0, maxT - 1)
                        val osmMaxY = (maxT - 1 - ytmin).coerceIn(0, maxT - 1)
                        val (latN, lonW) = TactixGeoMath.globalPixelToLatLon(xtmin.toDouble(), osmMinY.toDouble(), zoom, 1)
                        val (latS, lonE) = TactixGeoMath.globalPixelToLatLon((xtmax + 1).toDouble(), (osmMaxY + 1).toDouble(), zoom, 1)
                        computedBounds = LatLonBounds(
                            minLat = minOf(latS, latN),
                            minLon = minOf(lonW, lonE),
                            maxLat = maxOf(latS, latN),
                            maxLon = maxOf(lonW, lonE),
                        )
                    }
                }
                "@LEVEL" -> {
                    levelStartIdx = i
                    break
                }
            }
        }

        if (levelStartIdx >= 0) {
            var curLevel = -1
            for (i in levelStartIdx until numFiles) {
                val nm = entryNames[i]
                if (nm == "@LEVEL") {
                    curLevel++
                } else if (nm == "#END") {
                    break
                } else if (curLevel in levelOrder.indices) {
                    val sep = nm.indexOf('_')
                    if (sep > 0) {
                        val tx = nm.substring(0, sep).toIntOrNull()
                        val ty = nm.substring(sep + 1).toIntOrNull()
                        if (tx != null && ty != null) {
                            levelOrder[curLevel].tiles[packXY(tx, ty)] = dataStart + entryOffsets[i]
                        }
                    }
                }
            }
        }

        name = parsedName
        mapBounds = computedBounds
    }

    override fun availableZooms(): List<Int> = levels.keys.sorted()

    override fun bounds(): LatLonBounds? = mapBounds

    override fun tileSizeForZoom(zoom: Int): Int = levels[zoom]?.tileSize ?: 256

    @Synchronized
    override fun getTileBytes(zoom: Int, osmX: Int, osmY: Int): ByteArray? {
        val lvl = levels[zoom] ?: return null
        val n = 1 shl zoom.coerceIn(0, 22)
        // AQM stores TMS Y (origin bottom). Check standard (n - 1 - osmY) then GPXSee (n - osmY) fallback.
        val off = lvl.tiles[packXY(osmX, n - 1 - osmY)]
            ?: lvl.tiles[packXY(osmX, n - osmY)]
            ?: lvl.tiles[packXY(osmX, osmY)]
            ?: return null
        return runCatching { readBlob(off) }.getOrNull()
    }

    override fun close() {
        runCatching { raf.close() }
    }

    private fun readNullString(): String {
        val out = ArrayList<Byte>(32)
        while (true) {
            val b = raf.read()
            if (b <= 0) break
            out.add(b.toByte())
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun readAsciiSize(): Long {
        var value = 0L
        while (true) {
            val b = raf.read()
            if (b < 0) throw IllegalStateException("Unexpected EOF reading AQM size")
            if (b == 0) return value
            if (b in '0'.code..'9'.code) {
                value = value * 10L + (b - '0'.code)
            } else {
                throw IllegalArgumentException("Invalid digit in AQM size: $b")
            }
        }
    }

    private fun readBlob(offset: Long): ByteArray {
        raf.seek(offset)
        val size = readAsciiSize().toInt()
        require(size in 0..(16 * 1024 * 1024)) { "Invalid AQM blob size: $size" }
        val buf = ByteArray(size)
        raf.readFully(buf)
        return buf
    }

    private fun parseKv(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in text.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq > 0) {
                out[line.substring(0, eq).trim().lowercase(Locale.US)] = line.substring(eq + 1).trim()
            }
        }
        return out
    }

    private fun packXY(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
}

/**
 * Read-only `.mbtiles` (SQLite) reader using strictly parameterized queries.
 */
class MbTilesTileSource(override val file: File) : TactixTileSource {
    override val format: TactixMapFormat = TactixMapFormat.MBTILES
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
    override val name: String
    private val zooms: List<Int>
    private val mapBounds: LatLonBounds?

    init {
        var title = file.nameWithoutExtension
        var boundsParsed: LatLonBounds? = null
        runCatching {
            db.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0)?.lowercase(Locale.US) ?: continue
                    val v = c.getString(1) ?: continue
                    when (k) {
                        "name" -> if (v.isNotBlank()) title = v
                        "bounds" -> {
                            val p = v.split(',').mapNotNull { it.trim().toDoubleOrNull() }
                            if (p.size == 4) {
                                boundsParsed = LatLonBounds(p[1], p[0], p[3], p[2])
                            }
                        }
                    }
                }
            }
        }
        name = title
        mapBounds = boundsParsed
        zooms = buildList {
            runCatching {
                db.rawQuery("SELECT DISTINCT zoom_level FROM tiles ORDER BY zoom_level ASC", null).use { c ->
                    while (c.moveToNext()) add(c.getInt(0))
                }
            }
        }
    }

    override fun availableZooms(): List<Int> = zooms

    override fun bounds(): LatLonBounds? = mapBounds

    override fun tileSizeForZoom(zoom: Int): Int = 256

    override fun getTileBytes(zoom: Int, osmX: Int, osmY: Int): ByteArray? {
        val tmsY = (1 shl zoom.coerceIn(0, 22)) - 1 - osmY
        return runCatching {
            db.rawQuery(
                "SELECT tile_data FROM tiles WHERE zoom_level = ? AND tile_column = ? AND tile_row = ? LIMIT 1",
                arrayOf(zoom.toString(), osmX.toString(), tmsY.toString()),
            ).use { c -> if (c.moveToFirst()) c.getBlob(0) else null }
        }.getOrNull()
    }

    override fun close() {
        runCatching { db.close() }
    }
}

/**
 * Read-only RMaps/Locus/AlpineQuest `.sqlitedb` reader (`z = 17 - osmZoom`) using parameterized queries.
 */
class SqliteDbTileSource(override val file: File) : TactixTileSource {
    override val format: TactixMapFormat = TactixMapFormat.SQLITEDB
    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
    override val name: String = file.nameWithoutExtension
    private val zooms: List<Int>

    init {
        zooms = buildList {
            runCatching {
                db.rawQuery("SELECT DISTINCT z FROM tiles ORDER BY z DESC", null).use { c ->
                    while (c.moveToNext()) {
                        val osmZ = 17 - c.getInt(0)
                        if (osmZ in 0..22) add(osmZ)
                    }
                }
            }
        }.sorted()
    }

    override fun availableZooms(): List<Int> = zooms

    override fun bounds(): LatLonBounds? = null

    override fun tileSizeForZoom(zoom: Int): Int = 256

    override fun getTileBytes(zoom: Int, osmX: Int, osmY: Int): ByteArray? {
        val dbZ = 17 - zoom
        return runCatching {
            db.rawQuery(
                "SELECT image FROM tiles WHERE z = ? AND x = ? AND y = ? LIMIT 1",
                arrayOf(dbZ.toString(), osmX.toString(), osmY.toString()),
            ).use { c -> if (c.moveToFirst()) c.getBlob(0) else null }
        }.getOrNull()
    }

    override fun close() {
        runCatching { db.close() }
    }
}
