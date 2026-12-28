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
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider
import org.json.JSONArray
import org.json.JSONObject
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Bidirectional Wear Engine (0x34) router connecting the Tactix Lite Wearable watch app
 * with local AlpineQuest `.aqm`/`.mbtiles`/`.sqlitedb` maps, waypoints, and GPX tracks.
 */
object HuaweiTactixRouter {
    private val LOG = LoggerFactory.getLogger(HuaweiTactixRouter::class.java)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HuaweiTactixRouter").apply { isDaemon = true }
    }

    @JvmStatic
    fun isTactixCommand(json: JSONObject): Boolean {
        val type = json.optString("t", "")
        return type.startsWith("tactix_")
    }

    @JvmStatic
    fun onIncomingWatchMessage(
        ctx: Context?,
        sp: HuaweiSupportProvider?,
        srcPkg: String?,
        srcFp: String?,
        data: ByteArray?,
    ) {
        if (ctx == null || sp == null || data == null || data.isEmpty()) return
        val pkg = srcPkg?.trim().orEmpty()
        val text = String(data, StandardCharsets.UTF_8).trim()
        if (!text.startsWith("{")) return
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (!isTactixCommand(json) && pkg != TactixStore.getWatchBundleId(ctx)) return

        val cmd = json.optString("t", "")
        val fp = srcFp?.trim().orEmpty().ifBlank { null }
        executor.execute {
            runCatching {
                handleCommand(ctx.applicationContext, sp, pkg, fp, cmd, json)
            }.onFailure { err ->
                LOG.warn("Failed handling tactix cmd={} from {}", cmd, pkg, err)
            }
        }
    }

    @JvmStatic
    fun onIncomingWatchFile(
        ctx: Context?,
        sp: HuaweiSupportProvider?,
        srcPkg: String?,
        srcFp: String?,
        fileName: String?,
        savedPath: String?,
        bytes: ByteArray?,
    ) {
        if (ctx == null || bytes == null || bytes.isEmpty()) return
        val pkg = srcPkg?.trim().orEmpty()
        val name = fileName.orEmpty().lowercase()
        if (pkg != TactixStore.getWatchBundleId(ctx) && !name.startsWith("tactix_")) return

        if (name.endsWith(".json") && name.contains("track")) {
            runCatching {
                val obj = JSONObject(String(bytes, StandardCharsets.UTF_8))
                val trackId = obj.optString("id", "watch_${System.currentTimeMillis()}")
                val arr = obj.optJSONArray("pts") ?: JSONArray()
                val pts = parseCompactPoints(arr)
                if (pts.isNotEmpty()) {
                    TactixStore.appendTrackPoints(ctx, trackId, pts)
                    TactixStore.setLastWatchStatus(ctx, "Received track $trackId (${pts.size} pts)")
                }
            }
        } else if (name.endsWith(".gpx") || name.endsWith(".kml")) {
            runCatching {
                val parsed = TactixGeoMath.parseGpxOrKml(bytes, name.substringBeforeLast('.'), "watch")
                if (parsed.waypoints.isNotEmpty()) {
                    TactixStore.saveWaypoints(ctx, (parsed.waypoints + TactixStore.getWaypoints(ctx)).take(200))
                }
                for (trk in parsed.tracks) TactixStore.saveTrack(ctx, trk)
                TactixStore.setLastWatchStatus(ctx, "Received $fileName")
            }
        }
    }

    private fun handleCommand(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String,
        watchFp: String?,
        cmd: String,
        json: JSONObject,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        when (cmd) {
            "tactix_hello" -> {
                val ver = json.optString("ver", "?")
                val gps = json.optBoolean("gps", false)
                val batt = json.optInt("batt", -1)
                if (batt in 0..100) TactixStore.setWatchBatteryPct(ctx, batt)
                if (json.has("gpsMode")) TactixStore.setWatchGpsMode(ctx, json.optString("gpsMode", "oneshot"))
                if (json.has("nvg")) TactixStore.setNightVision(ctx, json.optInt("nvg", 0) == 1)
                val battSuffix = if (batt in 0..100) " · Batt $batt%" else ""
                TactixStore.setLastWatchStatus(ctx, "Connected v$ver (GPS=${if (gps) "OK" else "wait"}$battSuffix)")
                val reply = JSONObject()
                    .put("t", "tactix_ack")
                    .put("maps", TactixStore.listMaps(ctx).size)
                    .put("wps", TactixStore.getWaypoints(ctx).size)
                    .put("z", TactixStore.getDefaultZoom(ctx))
                    .toString()
                bridge.sendMessage(watchPkg, watchFp, null, null, reply.toByteArray(StandardCharsets.UTF_8), null, null)
                pushWatchSystemState(ctx, sp, watchPkg, watchFp)
                if (!TactixStore.isStealthMode(ctx)) {
                    TactixOpsecController.pushPhoneGpsAndTime(ctx, sp, watchPkg, watchFp)
                }
            }
            "tactix_gps_req" -> {
                if (!TactixStore.isStealthMode(ctx)) {
                    TactixOpsecController.pushPhoneGpsAndTime(ctx, sp, watchPkg, watchFp)
                }
            }
            "tactix_sys_req" -> {
                pushWatchSystemState(ctx, sp, watchPkg, watchFp)
            }
            "tactix_sys_set" -> {
                val key = json.optString("key", "")
                val enabled = json.optInt("val", 0) == 1
                if (key.isNotBlank()) {
                    TactixOpsecController.applyWatchSystemSetting(ctx, sp, key, enabled)
                }
            }
            "tactix_alarm_set" -> {
                val mins = json.optInt("mins", 30).coerceIn(1, 1440)
                val label = json.optString("label", "TACTIX +${mins}m")
                val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, mins) }
                val res = TactixOpsecController.scheduleSilentWatchAlarm(
                    ctx,
                    sp.device,
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    label,
                )
                val reply = JSONObject()
                    .put("t", "tactix_alarm_ok")
                    .put("ok", res.isSuccess)
                    .put("msg", res.getOrElse { it.message ?: "Alarm fail" }.take(28))
                    .toString()
                bridge.sendMessage(watchPkg, watchFp, null, null, reply.toByteArray(StandardCharsets.UTF_8), null, null)
            }
            "tactix_status" -> {
                val batt = json.optInt("batt", -1)
                if (batt in 0..100) TactixStore.setWatchBatteryPct(ctx, batt)
                if (json.has("gpsMode")) TactixStore.setWatchGpsMode(ctx, json.optString("gpsMode", "oneshot"))
            }
            "tactix_opsec" -> {
                val nvg = json.optInt("nvg", 0) == 1
                val stealth = json.optInt("stealth", 0) == 1
                if (json.has("gpsMode")) TactixStore.setWatchGpsMode(ctx, json.optString("gpsMode", "oneshot"))
                if (stealth) {
                    TactixOpsecController.applyStealthMode(ctx, sp, enable = true, disconnectBle = false)
                } else {
                    TactixOpsecController.applyNvgBlackout(ctx, sp, enable = nvg)
                }
            }
            "tactix_wiped" -> {
                TactixStore.setLastWatchStatus(ctx, "Watch confirmed data wipe")
            }
            "tactix_tile_req" -> {
                if (TactixStore.isStealthMode(ctx) || !TactixStore.isAutoTileReply(ctx)) return
                val (fallbackLat, fallbackLon) = TactixStore.getLastCenter(ctx)
                val lat = json.optDouble("lat", fallbackLat).takeIf { it.isFinite() } ?: fallbackLat
                val lon = json.optDouble("lon", fallbackLon).takeIf { it.isFinite() } ?: fallbackLon
                val zoom = json.optInt("z", TactixStore.getDefaultZoom(ctx)).coerceIn(2, 18)
                val nvg = json.optInt("nvg", if (TactixStore.isNightVision(ctx)) 1 else 0) == 1
                TactixStore.setLastCenter(ctx, lat, lon)
                pushCurrentTile(ctx, sp, watchPkg, watchFp, lat, lon, zoom, nvg)
            }
            "tactix_wp_add" -> {
                val lat = json.optDouble("lat", Double.NaN)
                val lon = json.optDouble("lon", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) return
                val name = json.optString("name", "").ifBlank { "WP-${TactixStore.getWaypoints(ctx).size + 1}" }.take(40)
                val ele = json.optDouble("ele", 0.0).let { if (it.isFinite()) it else 0.0 }
                val wp = TactixWaypoint(
                    id = "w_${System.currentTimeMillis()}",
                    name = name,
                    lat = lat,
                    lon = lon,
                    ele = ele,
                    createdAt = System.currentTimeMillis(),
                    source = "watch",
                )
                TactixStore.addWaypoint(ctx, wp)
                TactixStore.setLastWatchStatus(ctx, "Saved WP: $name")
                val reply = JSONObject()
                    .put("t", "tactix_wp_ok")
                    .put("name", name.take(24))
                    .toString()
                bridge.sendMessage(watchPkg, watchFp, null, null, reply.toByteArray(StandardCharsets.UTF_8), null, null)
                pushWatchSystemState(ctx, sp, watchPkg, watchFp)
                if (!TactixStore.isStealthMode(ctx)) {
                    TactixOpsecController.pushPhoneGpsAndTime(ctx, sp, watchPkg, watchFp)
                }
            }
            "tactix_gps_req" -> {
                if (!TactixStore.isStealthMode(ctx)) {
                    TactixOpsecController.pushPhoneGpsAndTime(ctx, sp, watchPkg, watchFp)
                }
            }
            "tactix_sys_req" -> {
                pushWatchSystemState(ctx, sp, watchPkg, watchFp)
            }
            "tactix_sys_set" -> {
                val key = json.optString("key", "")
                val enabled = json.optInt("val", 0) == 1
                if (key.isNotBlank()) {
                    TactixOpsecController.applyWatchSystemSetting(ctx, sp, key, enabled)
                }
            }
            "tactix_alarm_set" -> {
                val mins = json.optInt("mins", 30).coerceIn(1, 1440)
                val label = json.optString("label", "TACTIX +${mins}m")
                val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, mins) }
                val res = TactixOpsecController.scheduleSilentWatchAlarm(
                    ctx,
                    sp.device,
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    label,
                )
                val reply = JSONObject()
                    .put("t", "tactix_alarm_ok")
                    .put("ok", res.isSuccess)
                    .put("msg", res.getOrElse { it.message ?: "Alarm fail" }.take(28))
                    .toString()
                bridge.sendMessage(watchPkg, watchFp, null, null, reply.toByteArray(StandardCharsets.UTF_8), null, null)
            }
            "tactix_wps_req" -> {
                pushWaypoints(ctx, sp, watchPkg, watchFp)
            }
            "tactix_track_pts" -> {
                // Stealth OPSEC guarantee: never log track points while Stealth Mode is enabled.
                if (TactixStore.isStealthMode(ctx)) return
                val trackId = json.optString("id", "watch_track")
                val arr = json.optJSONArray("pts") ?: JSONArray()
                val pts = parseCompactPoints(arr)
                if (pts.isNotEmpty()) {
                    TactixStore.appendTrackPoints(ctx, trackId, pts)
                    TactixStore.setLastWatchStatus(ctx, "Track $trackId +${pts.size} pts")
                    val ack = JSONObject().put("t", "tactix_trk_ok").put("n", pts.size).toString()
                    bridge.sendMessage(watchPkg, watchFp, null, null, ack.toByteArray(StandardCharsets.UTF_8), null, null)
                }
            }
        }
    }

    fun pushCurrentTile(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
        lat: Double,
        lon: Double,
        zoom: Int = TactixStore.getDefaultZoom(ctx),
        nightVision: Boolean = TactixStore.isNightVision(ctx),
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val mapFile = TactixStore.getActiveMapFile(ctx)
        val tracks = TactixStore.listTracks(ctx)
        val wps = TactixStore.getWaypoints(ctx)
        val tileSize = TactixStore.getTileSize(ctx)

        val rendered = if (mapFile != null) {
            runCatching { TactixTileSourceFactory.open(mapFile) }.getOrNull()?.use { src ->
                TactixMapTileRenderer.renderCenteredTile(src, lat, lon, zoom, tileSize, tracks, wps, nightVision)
            }
        } else {
            null
        } ?: TactixMapTileRenderer.renderCenteredTile(null, lat, lon, zoom, tileSize, tracks, wps, nightVision)

        rendered.bitmap.recycle()
        val meta = JSONObject()
            .put("t", "tactix_tile_meta")
            .put("file", "tile_cur.jpg")
            .put("lat", Math.round(rendered.centerLat * 1_000_000.0) / 1_000_000.0)
            .put("lon", Math.round(rendered.centerLon * 1_000_000.0) / 1_000_000.0)
            .put("z", rendered.zoom)
            .put("spanM", rendered.spanMeters.toInt())
            .put("raster", rendered.hasRasterTiles)
            .toString()

        bridge.sendFile(
            watchPkg,
            watchFp,
            null,
            null,
            "tile_cur.jpg",
            rendered.jpegBytes,
            null,
        ) { ok, _, msg ->
            if (ok) {
                TactixStore.setLastWatchStatus(ctx, "Pushed tile Z${rendered.zoom} (${rendered.jpegBytes.size / 1024} KB)")
                bridge.sendMessage(watchPkg, watchFp, null, null, meta.toByteArray(StandardCharsets.UTF_8), null, null)
            } else {
                TactixStore.setLastWatchStatus(ctx, "Tile push failed: $msg")
            }
        }
    }

    fun pushOfflineAreaPack(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
        lat: Double,
        lon: Double,
        zoom: Int = TactixStore.getDefaultZoom(ctx),
        nightVision: Boolean = TactixStore.isNightVision(ctx),
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val mapFile = TactixStore.getActiveMapFile(ctx)
        val tracks = TactixStore.listTracks(ctx)
        val wps = TactixStore.getWaypoints(ctx)

        val assets = if (mapFile != null) {
            runCatching { TactixTileSourceFactory.open(mapFile) }.getOrNull()?.use { src ->
                TactixMapTileRenderer.exportOfflineAreaPack(src, lat, lon, zoom, tracks, wps, nightVision)
            }
        } else {
            null
        } ?: TactixMapTileRenderer.exportOfflineAreaPack(null, lat, lon, zoom, tracks, wps, nightVision)

        TactixStore.setLastWatchStatus(ctx, "Pushing ${assets.size} pack files…")
        fun sendNext(index: Int) {
            if (index >= assets.size) {
                TactixStore.setLastWatchStatus(ctx, "Offline 3x3 pack synced (${assets.size} files)")
                val done = JSONObject().put("t", "tactix_pack_ready").put("n", assets.size).toString()
                bridge.sendMessage(watchPkg, watchFp, null, null, done.toByteArray(StandardCharsets.UTF_8), null, null)
                return
            }
            val asset = assets[index]
            bridge.sendFile(watchPkg, watchFp, null, null, asset.fileName, asset.bytes, null) { ok, _, msg ->
                if (ok) {
                    sendNext(index + 1)
                } else {
                    TactixStore.setLastWatchStatus(ctx, "Pack failed at ${asset.fileName}: $msg")
                }
            }
        }
        sendNext(0)
    }

    fun pushWaypoints(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val compact = TactixStore.buildCompactWaypointsJson(ctx)
        bridge.sendMessage(watchPkg, watchFp, null, null, compact.toByteArray(StandardCharsets.UTF_8), null, null)
        TactixStore.setLastWatchStatus(ctx, "Waypoints synced (${TactixStore.getWaypoints(ctx).size})")
    }

    fun pushWatchSystemState(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val st = TactixOpsecController.readWatchSystemState(ctx, sp.device.address)
        val payload = JSONObject()
            .put("t", "tactix_sys_state")
            .put("leds", if (st.opticalLedsOn) 1 else 0)
            .put("lift", if (st.liftWakeOn) 1 else 0)
            .put("dnd", if (st.dndOn) 1 else 0)
            .put("notif", if (st.notificationsOn) 1 else 0)
            .put("disc", if (st.disconnectAlertOn) 1 else 0)
            .toString()
        bridge.sendMessage(watchPkg, watchFp, null, null, payload.toByteArray(StandardCharsets.UTF_8), null, null)
    }

    fun pushPhoneGps(
        ctx: Context,
        sp: HuaweiSupportProvider,
        lat: Double,
        lon: Double,
        alt: Double,
        acc: Float,
        src: String,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val payload = JSONObject()
            .put("t", "tactix_gps")
            .put("lat", Math.round(lat * 1_000_000.0) / 1_000_000.0)
            .put("lon", Math.round(lon * 1_000_000.0) / 1_000_000.0)
            .put("alt", Math.round(alt))
            .put("acc", Math.round(acc))
            .put("src", src.take(12))
            .toString()
        bridge.sendMessage(watchPkg, watchFp, null, null, payload.toByteArray(StandardCharsets.UTF_8), null, null)
    }

    fun pushWatchConfig(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val payload = JSONObject()
            .put("t", "tactix_cfg")
            .put("nvg", if (TactixStore.isNightVision(ctx)) 1 else 0)
            .put("nvgBright", TactixStore.getWatchNvgBrightness(ctx))
            .put("stealth", if (TactixStore.isStealthMode(ctx)) 1 else 0)
            .put("sensorsOff", if (TactixStore.isWatchSensorsKilled(ctx)) 1 else 0)
            .put("gpsMode", TactixStore.getWatchGpsMode(ctx))
            .toString()
        bridge.sendMessage(watchPkg, watchFp, null, null, payload.toByteArray(StandardCharsets.UTF_8), null, null)
    }

    fun pushWatchTimer(
        ctx: Context,
        sp: HuaweiSupportProvider,
        durationSec: Int,
        repeat: Boolean,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val safeSec = durationSec.coerceIn(60, 86400)
        val payload = JSONObject()
            .put("t", "tactix_timer_set")
            .put("sec", safeSec)
            .put("repeat", repeat)
            .toString()
        bridge.sendMessage(watchPkg, watchFp, null, null, payload.toByteArray(StandardCharsets.UTF_8), null, null)
        TactixStore.setLastWatchStatus(ctx, "Pushed ${safeSec / 60}m timer${if (repeat) " (repeat)" else ""}")
    }

    fun sendWatchKillSwitch(
        ctx: Context,
        sp: HuaweiSupportProvider,
        watchPkg: String = TactixStore.getWatchBundleId(ctx),
        watchFp: String? = null,
    ) {
        val bridge = sp.huaweiP2PCustomAppBridge ?: return
        val payload = JSONObject().put("t", "tactix_kill_switch").toString()
        bridge.sendMessage(watchPkg, watchFp, null, null, payload.toByteArray(StandardCharsets.UTF_8), null, null)
    }

    private fun parseCompactPoints(arr: JSONArray): List<TactixPoint> = buildList {
        for (i in 0 until arr.length()) {
            val item = arr.optJSONArray(i)
            if (item != null && item.length() >= 2) {
                val lat = item.optDouble(0, Double.NaN)
                val lon = item.optDouble(1, Double.NaN)
                val ele = if (item.length() >= 3) item.optDouble(2, 0.0) else 0.0
                if (lat.isFinite() && lon.isFinite()) add(TactixPoint(lat, lon, if (ele.isFinite()) ele else 0.0))
            } else {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optDouble("la", obj.optDouble("lat", Double.NaN))
                val lon = obj.optDouble("lo", obj.optDouble("lon", Double.NaN))
                val ele = obj.optDouble("el", obj.optDouble("ele", 0.0))
                if (lat.isFinite() && lon.isFinite()) add(TactixPoint(lat, lon, if (ele.isFinite()) ele else 0.0))
            }
        }
    }
}
