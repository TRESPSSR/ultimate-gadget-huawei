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

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Local offline storage for the Tactix & AlpineQuest bridge:
 * imported `.aqm`/`.mbtiles`/`.sqlitedb` maps, waypoints, GPX tracks, and preferences.
 */
object TactixStore {
    const val ACTION_TACTIX_UPDATED = "nodomain.freeyourgadget.gadgetbridge.huawei.tactix.UPDATED"
    const val DEFAULT_WATCH_BUNDLE_ID = "com.trespssr.tactix"

    private const val PREFS = "huawei_tactix_prefs"
    private const val KEY_WATCH_BUNDLE = "watch_bundle_id"
    private const val KEY_ACTIVE_MAP = "active_map_file"
    private const val KEY_ZOOM = "default_zoom"
    private const val KEY_TILE_SIZE = "tile_size"
    private const val KEY_NVG = "night_vision"
    private const val KEY_AUTO_REPLY = "auto_tile_reply"
    private const val KEY_LAST_LAT = "last_lat"
    private const val KEY_LAST_LON = "last_lon"
    private const val KEY_LAST_WATCH_STATUS = "last_watch_status"
    private const val KEY_STEALTH = "stealth_mode"
    private const val KEY_SENSORS_KILLED = "watch_sensors_killed"
    private const val KEY_GPS_MODE = "watch_gps_mode"
    private const val KEY_NVG_BRIGHTNESS = "watch_nvg_brightness"
    private const val KEY_WATCH_BATTERY_PCT = "watch_battery_pct"
    private const val KEY_NORMAL_PREFS_SNAPSHOT = "normal_prefs_snapshot"

    private fun rootDir(ctx: Context): File = File(ctx.filesDir, "tactix").apply { mkdirs() }
    fun mapsDir(ctx: Context): File = File(rootDir(ctx), "maps").apply { mkdirs() }
    fun tracksDir(ctx: Context): File = File(rootDir(ctx), "tracks").apply { mkdirs() }
    fun exportsDir(ctx: Context): File = File(rootDir(ctx), "exports").apply { mkdirs() }
    private fun waypointsFile(ctx: Context): File = File(rootDir(ctx), "waypoints.json")

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun getWatchBundleId(ctx: Context): String =
        prefs(ctx).getString(KEY_WATCH_BUNDLE, DEFAULT_WATCH_BUNDLE_ID)?.trim().orEmpty()
            .ifBlank { DEFAULT_WATCH_BUNDLE_ID }

    fun setWatchBundleId(ctx: Context, bundleId: String) {
        prefs(ctx).edit().putString(KEY_WATCH_BUNDLE, bundleId.trim().ifBlank { DEFAULT_WATCH_BUNDLE_ID }).apply()
        notifyUpdated(ctx)
    }

    fun getActiveMapFileName(ctx: Context): String? = prefs(ctx).getString(KEY_ACTIVE_MAP, null)

    fun setActiveMapFileName(ctx: Context, name: String?) {
        prefs(ctx).edit().putString(KEY_ACTIVE_MAP, name).apply()
        notifyUpdated(ctx)
    }

    fun getDefaultZoom(ctx: Context): Int = prefs(ctx).getInt(KEY_ZOOM, 14).coerceIn(2, 18)

    fun setDefaultZoom(ctx: Context, zoom: Int) {
        prefs(ctx).edit().putInt(KEY_ZOOM, zoom.coerceIn(2, 18)).apply()
    }

    fun getTileSize(ctx: Context): Int = prefs(ctx).getInt(KEY_TILE_SIZE, 240).coerceIn(160, 360)

    fun setTileSize(ctx: Context, size: Int) {
        prefs(ctx).edit().putInt(KEY_TILE_SIZE, size.coerceIn(160, 360)).apply()
    }

    fun isNightVision(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NVG, false)

    fun setNightVision(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_NVG, enabled).apply()
    }

    fun isAutoTileReply(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_REPLY, true)

    fun setAutoTileReply(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_REPLY, enabled).apply()
    }

    fun isStealthMode(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_STEALTH, false)

    fun setStealthMode(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_STEALTH, enabled).apply()
        notifyUpdated(ctx)
    }

    fun isWatchSensorsKilled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SENSORS_KILLED, false)

    fun setWatchSensorsKilled(ctx: Context, killed: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SENSORS_KILLED, killed).apply()
        notifyUpdated(ctx)
    }

    fun getWatchGpsMode(ctx: Context): String = prefs(ctx).getString(KEY_GPS_MODE, "oneshot") ?: "oneshot"

    fun setWatchGpsMode(ctx: Context, mode: String) {
        val norm = WatchGpsMode.fromWire(mode).wireValue
        prefs(ctx).edit().putString(KEY_GPS_MODE, norm).apply()
        notifyUpdated(ctx)
    }

    fun getWatchNvgBrightness(ctx: Context): Int = prefs(ctx).getInt(KEY_NVG_BRIGHTNESS, 5).coerceIn(1, 20)

    fun setWatchNvgBrightness(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt(KEY_NVG_BRIGHTNESS, value.coerceIn(1, 20)).apply()
    }

    fun getWatchBatteryPct(ctx: Context): Int = prefs(ctx).getInt(KEY_WATCH_BATTERY_PCT, -1)

    fun setWatchBatteryPct(ctx: Context, pct: Int) {
        prefs(ctx).edit().putInt(KEY_WATCH_BATTERY_PCT, pct.coerceIn(-1, 100)).apply()
        notifyUpdated(ctx)
    }

    fun getNormalPrefsSnapshotJson(ctx: Context): String? = prefs(ctx).getString(KEY_NORMAL_PREFS_SNAPSHOT, null)

    fun setNormalPrefsSnapshotJson(ctx: Context, json: String?) {
        prefs(ctx).edit().putString(KEY_NORMAL_PREFS_SNAPSHOT, json).apply()
    }

    /** Emergency Kill Switch: wipes all local tactical maps, tracks, exports, waypoints, and cached coords. */
    @Synchronized
    fun wipeAllTacticalData(ctx: Context): Int {
        var count = 0
        listOf(mapsDir(ctx), tracksDir(ctx), exportsDir(ctx)).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.delete()) count++
            }
        }
        val wpFile = waypointsFile(ctx)
        if (wpFile.isFile) {
            wpFile.writeText("[]", StandardCharsets.UTF_8)
            if (wpFile.delete()) count++
        }
        prefs(ctx).edit()
            .putLong(KEY_LAST_LAT, java.lang.Double.doubleToRawLongBits(0.0))
            .putLong(KEY_LAST_LON, java.lang.Double.doubleToRawLongBits(0.0))
            .remove(KEY_ACTIVE_MAP)
            .putString(KEY_LAST_WATCH_STATUS, "Tactical data wiped")
            .apply()
        notifyUpdated(ctx)
        return count
    }

    fun getLastCenter(ctx: Context): Pair<Double, Double> {
        val lat = java.lang.Double.longBitsToDouble(prefs(ctx).getLong(KEY_LAST_LAT, java.lang.Double.doubleToRawLongBits(40.7128)))
        val lon = java.lang.Double.longBitsToDouble(prefs(ctx).getLong(KEY_LAST_LON, java.lang.Double.doubleToRawLongBits(-74.0060)))
        return lat to lon
    }

    fun setLastCenter(ctx: Context, lat: Double, lon: Double) {
        prefs(ctx).edit()
            .putLong(KEY_LAST_LAT, java.lang.Double.doubleToRawLongBits(lat))
            .putLong(KEY_LAST_LON, java.lang.Double.doubleToRawLongBits(lon))
            .apply()
    }

    fun getLastWatchStatus(ctx: Context): String = prefs(ctx).getString(KEY_LAST_WATCH_STATUS, "").orEmpty()

    fun setLastWatchStatus(ctx: Context, status: String) {
        prefs(ctx).edit().putString(KEY_LAST_WATCH_STATUS, status).apply()
        notifyUpdated(ctx)
    }

    fun listMaps(ctx: Context): List<File> =
        mapsDir(ctx).listFiles { f ->
            f.isFile && (
                f.name.endsWith(".aqm", ignoreCase = true) ||
                    f.name.endsWith(".mbtiles", ignoreCase = true) ||
                    f.name.endsWith(".sqlitedb", ignoreCase = true)
                )
        }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun getActiveMapFile(ctx: Context): File? {
        val preferred = getActiveMapFileName(ctx)
        val all = listMaps(ctx)
        return all.firstOrNull { it.name == preferred } ?: all.firstOrNull()
    }

    fun importMap(ctx: Context, uri: Uri): Result<File> = runCatching {
        val rawName = queryDisplayName(ctx, uri) ?: "map_${System.currentTimeMillis()}.aqm"
        val safeName = sanitize(rawName)
        val dest = File(mapsDir(ctx), safeName)
        ctx.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open map file" }
            dest.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
        }
        // Quick validation that the archive opens cleanly.
        TactixTileSourceFactory.open(dest).use { src ->
            src.bounds()?.let { setLastCenter(ctx, it.centerLat, it.centerLon) }
            src.availableZooms().maxOrNull()?.let { maxZ ->
                if (getDefaultZoom(ctx) > maxZ) setDefaultZoom(ctx, maxZ)
            }
        }
        setActiveMapFileName(ctx, dest.name)
        notifyUpdated(ctx)
        dest
    }

    fun deleteMap(ctx: Context, name: String): Boolean {
        val deleted = File(mapsDir(ctx), sanitize(name)).takeIf { it.isFile }?.delete() ?: false
        if (deleted && getActiveMapFileName(ctx) == name) {
            setActiveMapFileName(ctx, listMaps(ctx).firstOrNull()?.name)
        }
        notifyUpdated(ctx)
        return deleted
    }

    @Synchronized
    fun getWaypoints(ctx: Context): List<TactixWaypoint> {
        val f = waypointsFile(ctx)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText(StandardCharsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        TactixWaypoint(
                            id = o.optString("id", "wp_$i"),
                            name = o.optString("name", "WP"),
                            lat = o.optDouble("lat", 0.0),
                            lon = o.optDouble("lon", 0.0),
                            ele = o.optDouble("ele", 0.0),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            source = o.optString("source", "phone"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveWaypoints(ctx: Context, list: List<TactixWaypoint>) {
        val arr = JSONArray()
        for (wp in list) {
            arr.put(
                JSONObject()
                    .put("id", wp.id)
                    .put("name", wp.name)
                    .put("lat", wp.lat)
                    .put("lon", wp.lon)
                    .put("ele", wp.ele)
                    .put("createdAt", wp.createdAt)
                    .put("source", wp.source),
            )
        }
        waypointsFile(ctx).writeText(arr.toString(), StandardCharsets.UTF_8)
        notifyUpdated(ctx)
    }

    @Synchronized
    fun addWaypoint(ctx: Context, wp: TactixWaypoint): List<TactixWaypoint> {
        val current = getWaypoints(ctx).toMutableList()
        current.add(0, wp)
        saveWaypoints(ctx, current.take(200))
        exportWaypointsGpx(ctx)
        return current
    }

    @Synchronized
    fun deleteWaypoint(ctx: Context, id: String) {
        val filtered = getWaypoints(ctx).filterNot { it.id == id }
        saveWaypoints(ctx, filtered)
    }

    fun exportWaypointsGpx(ctx: Context): File {
        val dest = File(exportsDir(ctx), "tactix_waypoints.gpx")
        dest.writeText(TactixGeoMath.exportGpx("Tactix Waypoints", waypoints = getWaypoints(ctx)), StandardCharsets.UTF_8)
        return dest
    }

    fun exportSingleWaypointGpx(ctx: Context, wp: TactixWaypoint): File {
        val safe = sanitize(wp.name.replace(' ', '_')).ifBlank { "waypoint" }
        val dest = File(exportsDir(ctx), "$safe.gpx")
        dest.writeText(TactixGeoMath.exportGpx(wp.name, waypoints = listOf(wp)), StandardCharsets.UTF_8)
        return dest
    }

    fun listTracks(ctx: Context): List<TactixTrack> =
        tracksDir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".gpx", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { file ->
                runCatching {
                    val parsed = file.inputStream().use {
                        TactixGeoMath.parseGpx(it, file.nameWithoutExtension, "saved")
                    }
                    parsed.tracks.firstOrNull()?.copy(
                        fileName = file.name,
                        updatedAt = file.lastModified(),
                    )
                }.getOrNull()
            } ?: emptyList()

    fun saveTrack(ctx: Context, track: TactixTrack): File {
        val fileName = sanitize(track.fileName).let { if (it.endsWith(".gpx", true)) it else "$it.gpx" }
        val dest = File(tracksDir(ctx), fileName)
        dest.writeText(TactixGeoMath.exportGpx(track.name, tracks = listOf(track)), StandardCharsets.UTF_8)
        notifyUpdated(ctx)
        return dest
    }

    @Synchronized
    fun appendTrackPoints(ctx: Context, trackId: String, newPoints: List<TactixPoint>): File? {
        if (newPoints.isEmpty()) return null
        val safeId = sanitize(trackId.replace(Regex("[^A-Za-z0-9_-]+"), "_")).ifBlank { "watch_track" }
        val file = File(tracksDir(ctx), "$safeId.gpx")
        val existing = if (file.isFile) {
            runCatching {
                file.inputStream().use { TactixGeoMath.parseGpx(it, safeId, "watch").tracks.firstOrNull()?.points.orEmpty() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val merged = existing + newPoints
        return saveTrack(ctx, TactixTrack(safeId, safeId, merged, "$safeId.gpx", System.currentTimeMillis(), "watch"))
    }

    fun importGpxOrKml(ctx: Context, uri: Uri): Result<Pair<Int, Int>> = runCatching {
        val display = queryDisplayName(ctx, uri)?.substringBeforeLast('.') ?: "import_${System.currentTimeMillis()}"
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Cannot open file")
        val parsed = TactixGeoMath.parseGpxOrKml(bytes, display, "alpinequest")
        if (parsed.waypoints.isNotEmpty()) {
            val existing = getWaypoints(ctx)
            saveWaypoints(ctx, (parsed.waypoints + existing).take(200))
        }
        for (trk in parsed.tracks) {
            saveTrack(ctx, trk)
        }
        notifyUpdated(ctx)
        parsed.waypoints.size to parsed.tracks.size
    }

    fun deleteTrack(ctx: Context, fileName: String): Boolean {
        val ok = File(tracksDir(ctx), sanitize(fileName)).takeIf { it.isFile }?.delete() ?: false
        notifyUpdated(ctx)
        return ok
    }

    fun buildCompactWaypointsJson(ctx: Context, maxBytes: Int = 900): String {
        val arr = JSONArray()
        for (wp in getWaypoints(ctx).take(12)) {
            arr.put(
                JSONObject()
                    .put("n", wp.name.take(16))
                    .put("la", Math.round(wp.lat * 1_000_000.0) / 1_000_000.0)
                    .put("lo", Math.round(wp.lon * 1_000_000.0) / 1_000_000.0)
                    .put("el", wp.ele.toInt()),
            )
            val candidate = JSONObject().put("t", "tactix_wps").put("wps", arr).toString()
            if (candidate.toByteArray(StandardCharsets.UTF_8).size > maxBytes) {
                arr.remove(arr.length() - 1)
                break
            }
        }
        return JSONObject().put("t", "tactix_wps").put("wps", arr).toString()
    }

    fun notifyUpdated(ctx: Context) {
        LocalBroadcastManager.getInstance(ctx.applicationContext).sendBroadcast(Intent(ACTION_TACTIX_UPDATED))
    }

    private fun sanitize(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').replace("\u0000", "").trim()

    private fun queryDisplayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
