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

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.floor

data class RenderedWatchTile(
    val bitmap: Bitmap,
    val jpegBytes: ByteArray,
    val centerLat: Double,
    val centerLon: Double,
    val zoom: Int,
    val spanMeters: Double,
    val hasRasterTiles: Boolean,
)

data class OfflinePackAsset(
    val fileName: String,
    val bytes: ByteArray,
)

/**
 * Renders crisp watch-sized tactical raster tiles from AlpineQuest `.aqm`, `.mbtiles`, or `.sqlitedb`
 * maps with GPX track, waypoint, MGRS grid, scale bar, and optional Red-Shift NVG overlays.
 */
object TactixMapTileRenderer {

    fun renderCenteredTile(
        source: TactixTileSource?,
        centerLat: Double,
        centerLon: Double,
        requestedZoom: Int,
        outputSize: Int = 240,
        tracks: List<TactixTrack> = emptyList(),
        waypoints: List<TactixWaypoint> = emptyList(),
        nightVision: Boolean = false,
        jpegQuality: Int = 78,
    ): RenderedWatchTile {
        val size = outputSize.coerceIn(160, 466)
        val zoom = resolveZoom(source, requestedZoom)
        val tileSize = source?.tileSizeForZoom(zoom) ?: 256
        val (centerPx, centerPy) = TactixGeoMath.latLonToGlobalPixel(centerLat, centerLon, zoom, tileSize)
        val topLeftPx = centerPx - size / 2.0
        val topLeftPy = centerPy - size / 2.0

        val baseBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(baseBitmap)
        canvas.drawColor(Color.rgb(12, 16, 14))

        var drewRaster = false
        if (source != null) {
            val n = 1 shl zoom.coerceIn(0, 22)
            val minTx = floor(topLeftPx / tileSize).toInt()
            val maxTx = floor((topLeftPx + size) / tileSize).toInt()
            val minTy = floor(topLeftPy / tileSize).toInt()
            val maxTy = floor((topLeftPy + size) / tileSize).toInt()
            for (tx in minTx..maxTx) {
                for (ty in minTy..maxTy) {
                    val wrappedX = ((tx % n) + n) % n
                    if (ty < 0 || ty >= n) continue
                    val raw = source.getTileBytes(zoom, wrappedX, ty) ?: continue
                    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: continue
                    val dstX = (tx * tileSize - topLeftPx).toFloat()
                    val dstY = (ty * tileSize - topLeftPy).toFloat()
                    canvas.drawBitmap(decoded, null, RectF(dstX, dstY, dstX + tileSize, dstY + tileSize), null)
                    decoded.recycle()
                    drewRaster = true
                }
            }
        }

        if (!drewRaster) {
            drawTacticalGrid(canvas, size)
        }

        // Draw GPX tracks
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (nightVision) Color.rgb(255, 80, 40) else Color.rgb(255, 196, 0)
            strokeWidth = 3f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (trk in tracks) {
            val path = Path()
            var started = false
            for (pt in trk.points) {
                val (gx, gy) = TactixGeoMath.latLonToGlobalPixel(pt.lat, pt.lon, zoom, tileSize)
                val sx = (gx - topLeftPx).toFloat()
                val sy = (gy - topLeftPy).toFloat()
                if (!started) {
                    path.moveTo(sx, sy)
                    started = true
                } else {
                    path.lineTo(sx, sy)
                }
            }
            if (started) canvas.drawPath(path, trackPaint)
        }

        // Draw waypoints
        val wpFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (nightVision) Color.rgb(255, 48, 32) else Color.rgb(0, 229, 255)
            style = Paint.Style.FILL
        }
        val wpText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (nightVision) Color.rgb(255, 120, 80) else Color.WHITE
            textSize = 11f
            setShadowLayer(2f, 0f, 0f, Color.BLACK)
        }
        for (wp in waypoints) {
            val (gx, gy) = TactixGeoMath.latLonToGlobalPixel(wp.lat, wp.lon, zoom, tileSize)
            val sx = (gx - topLeftPx).toFloat()
            val sy = (gy - topLeftPy).toFloat()
            if (sx in -20f..(size + 20f) && sy in -20f..(size + 20f)) {
                val d = 5f
                val diamond = Path().apply {
                    moveTo(sx, sy - d)
                    lineTo(sx + d, sy)
                    lineTo(sx, sy + d)
                    lineTo(sx - d, sy)
                    close()
                }
                canvas.drawPath(diamond, wpFill)
                canvas.drawText(wp.name.take(10), sx + 7f, sy + 4f, wpText)
            }
        }

        val finalBitmap = if (nightVision) {
            applyRedShift(baseBitmap).also { baseBitmap.recycle() }
        } else {
            baseBitmap
        }

        val hudCanvas = Canvas(finalBitmap)
        val mpp = TactixGeoMath.metersPerPixel(centerLat, zoom, tileSize)
        val spanMeters = mpp * size
        drawHud(hudCanvas, size, zoom, spanMeters, centerLat, centerLon, nightVision)

        val out = ByteArrayOutputStream()
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(50, 92), out)
        return RenderedWatchTile(
            bitmap = finalBitmap,
            jpegBytes = out.toByteArray(),
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = zoom,
            spanMeters = spanMeters,
            hasRasterTiles = drewRaster,
        )
    }

    /**
     * Generates a compact 3x3 grid of watch tiles plus a JSON manifest for phone-off use on the watch.
     */
    fun exportOfflineAreaPack(
        source: TactixTileSource?,
        centerLat: Double,
        centerLon: Double,
        requestedZoom: Int,
        tracks: List<TactixTrack>,
        waypoints: List<TactixWaypoint>,
        nightVision: Boolean,
        tilePx: Int = 200,
    ): List<OfflinePackAsset> {
        val zoom = resolveZoom(source, requestedZoom)
        val tileSize = source?.tileSizeForZoom(zoom) ?: 256
        val mpp = TactixGeoMath.metersPerPixel(centerLat, zoom, tileSize)
        val stepMeters = mpp * tilePx
        val (cx, cy) = TactixGeoMath.latLonToGlobalPixel(centerLat, centerLon, zoom, tileSize)

        val assets = mutableListOf<OfflinePackAsset>()
        val manifestTiles = JSONArray()
        for (dy in -1..1) {
            for (dx in -1..1) {
                val (lat, lon) = TactixGeoMath.globalPixelToLatLon(cx + dx * tilePx, cy + dy * tilePx, zoom, tileSize)
                val rendered = renderCenteredTile(
                    source = source,
                    centerLat = lat,
                    centerLon = lon,
                    requestedZoom = zoom,
                    outputSize = tilePx,
                    tracks = tracks,
                    waypoints = waypoints,
                    nightVision = nightVision,
                    jpegQuality = 72,
                )
                val fname = "tile_${dx + 1}_${dy + 1}.jpg"
                assets += OfflinePackAsset(fname, rendered.jpegBytes)
                rendered.bitmap.recycle()
                manifestTiles.put(
                    JSONObject()
                        .put("f", fname)
                        .put("dx", dx)
                        .put("dy", dy)
                        .put("lat", round6(lat))
                        .put("lon", round6(lon)),
                )
            }
        }

        val wpJson = JSONArray()
        for (wp in waypoints.take(40)) {
            wpJson.put(
                JSONObject()
                    .put("n", wp.name.take(18))
                    .put("la", round6(wp.lat))
                    .put("lo", round6(wp.lon))
                    .put("el", wp.ele.toInt()),
            )
        }
        val manifest = JSONObject()
            .put("z", zoom)
            .put("lat", round6(centerLat))
            .put("lon", round6(centerLon))
            .put("spanM", stepMeters.toInt())
            .put("tiles", manifestTiles)
            .put("wps", wpJson)
        assets += OfflinePackAsset("tactix_pack.json", manifest.toString().toByteArray(Charsets.UTF_8))
        return assets
    }

    private fun resolveZoom(source: TactixTileSource?, requestedZoom: Int): Int {
        val zooms = source?.availableZooms().orEmpty()
        if (zooms.isEmpty()) return requestedZoom.coerceIn(2, 18)
        return zooms.minByOrNull { kotlin.math.abs(it - requestedZoom) } ?: requestedZoom
    }

    private fun drawTacticalGrid(canvas: Canvas, size: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 64, 140, 88)
            strokeWidth = 1f
        }
        val step = size / 6f
        var i = step
        while (i < size) {
            canvas.drawLine(i, 0f, i, size.toFloat(), p)
            canvas.drawLine(0f, i, size.toFloat(), i, p)
            i += step
        }
    }

    private fun drawHud(
        canvas: Canvas,
        size: Int,
        zoom: Int,
        spanMeters: Double,
        lat: Double,
        lon: Double,
        nightVision: Boolean,
    ) {
        val half = size / 2f
        val accent = if (nightVision) Color.rgb(255, 64, 48) else Color.rgb(76, 255, 130)
        val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            strokeWidth = 1.5f
        }
        canvas.drawLine(half - 8f, half, half + 8f, half, cross)
        canvas.drawLine(half, half - 8f, half, half + 8f, cross)

        val bg = Paint().apply { color = Color.argb(165, 0, 0, 0) }
        canvas.drawRect(0f, size - 20f, size.toFloat(), size.toFloat(), bg)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 10f
        }
        val label = String.format(
            Locale.US,
            "Z%d %s  %s",
            zoom,
            TactixGeoMath.formatDistance(spanMeters),
            TactixGeoMath.toMgrs(lat, lon, 3).takeLast(11),
        )
        canvas.drawText(label, 6f, size - 6f, txt)
    }

    private fun applyRedShift(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ColorMatrix(
            floatArrayOf(
                0.70f, 0.25f, 0.05f, 0f, 0f,
                0.00f, 0.04f, 0.00f, 0f, 0f,
                0.00f, 0.00f, 0.02f, 0f, 0f,
                0.00f, 0.00f, 0.00f, 1f, 0f,
            ),
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun round6(v: Double): Double = kotlin.math.round(v * 1_000_000.0) / 1_000_000.0
}
