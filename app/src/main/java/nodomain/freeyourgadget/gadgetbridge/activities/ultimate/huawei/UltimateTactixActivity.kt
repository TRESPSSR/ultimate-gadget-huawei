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
package nodomain.freeyourgadget.gadgetbridge.activities.ultimate.huawei

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.install.UltimateInstallActivity
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.CardShape
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.LocalUltimatePalette
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.UltimateTheme
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiDeviceStateManager
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.AlpineQuestLauncher
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixGeoMath
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixMapTileRenderer
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixStore
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixTileSourceFactory
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixTrack
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixWaypoint
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import java.io.File
import java.util.Locale

class UltimateTactixActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val device = intent.getParcelableExtra<GBDevice>(GBDevice.EXTRA_DEVICE)
        if (device == null) {
            finish()
            return
        }
        setContent {
            UltimateTheme {
                TactixHubScreen(device = device, onBack = { finish() })
            }
        }
    }

    companion object {
        fun intent(context: Context, device: GBDevice): Intent =
            Intent(context, UltimateTactixActivity::class.java).apply {
                putExtra(GBDevice.EXTRA_DEVICE, device)
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TactixHubScreen(device: GBDevice, onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val lbm = LocalBroadcastManager.getInstance(context)
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                refreshTick++
            }
        }
        lbm.registerReceiver(rx, IntentFilter(TactixStore.ACTION_TACTIX_UPDATED))
        onDispose { lbm.unregisterReceiver(rx) }
    }

    val maps = remember(refreshTick) { TactixStore.listMaps(context) }
    val activeMap = remember(refreshTick) { TactixStore.getActiveMapFile(context) }
    val waypoints = remember(refreshTick) { TactixStore.getWaypoints(context) }
    val tracks = remember(refreshTick) { TactixStore.listTracks(context) }
    val statusText = remember(refreshTick) { TactixStore.getLastWatchStatus(context) }

    val (initLat, initLon) = remember { TactixStore.getLastCenter(context) }
    var latText by remember { mutableStateOf(String.format(Locale.US, "%.5f", initLat)) }
    var lonText by remember { mutableStateOf(String.format(Locale.US, "%.5f", initLon)) }
    var zoom by remember { mutableIntStateOf(TactixStore.getDefaultZoom(context)) }
    var nvg by remember { mutableStateOf(TactixStore.isNightVision(context)) }
    var autoReply by remember { mutableStateOf(TactixStore.isAutoTileReply(context)) }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewInfo by remember { mutableStateOf("") }

    val importMapLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = TactixStore.importMap(context, uri)
                withContext(Dispatchers.Main) {
                    res.onSuccess { f ->
                        val (newLat, newLon) = TactixStore.getLastCenter(context)
                        latText = String.format(Locale.US, "%.5f", newLat)
                        lonText = String.format(Locale.US, "%.5f", newLon)
                        zoom = TactixStore.getDefaultZoom(context)
                        Toast.makeText(context, "Imported ${f.name}", Toast.LENGTH_SHORT).show()
                        refreshTick++
                    }.onFailure { e ->
                        Toast.makeText(context, "Map import failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val importGeoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = TactixStore.importGpxOrKml(context, uri)
                withContext(Dispatchers.Main) {
                    res.onSuccess { (wpCount, trkCount) ->
                        Toast.makeText(context, "Imported $wpCount waypoints, $trkCount tracks", Toast.LENGTH_SHORT).show()
                        refreshTick++
                    }.onFailure { e ->
                        Toast.makeText(context, "GPX/KML import failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(activeMap, latText, lonText, zoom, nvg, refreshTick) {
        val lat = latText.toDoubleOrNull() ?: return@LaunchedEffect
        val lon = lonText.toDoubleOrNull() ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            val mapFile = activeMap
            val r = if (mapFile != null) {
                runCatching { TactixTileSourceFactory.open(mapFile) }.getOrNull()?.use { src ->
                    TactixMapTileRenderer.renderCenteredTile(src, lat, lon, zoom, 240, tracks, waypoints, nvg)
                }
            } else {
                null
            } ?: TactixMapTileRenderer.renderCenteredTile(null, lat, lon, zoom, 240, tracks, waypoints, nvg)
            val bmp = BitmapFactory.decodeByteArray(r.jpegBytes, 0, r.jpegBytes.size)?.asImageBitmap()
            r.bitmap.recycle()
            Triple(bmp, r.jpegBytes.size, r.hasRasterTiles to r.zoom)
        }
        previewBitmap = rendered.first
        val modeLabel = if (rendered.third.first) "Raster" else "Grid"
        previewInfo = "$modeLabel Z${rendered.third.second} · ${rendered.second / 1024} KB"
    }

    val tabs = listOf(
        stringResource(R.string.ult_tactix_tab_map),
        stringResource(R.string.ult_tactix_tab_alpine),
        stringResource(R.string.ult_tactix_tab_link),
    )

    Scaffold(
        containerColor = palette.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ult_tactix_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ult_back))
                    }
                },
                actions = {
                    IconButton(onClick = { context.startActivity(UltimateHuaweiDevActivity.intent(context, device)) }) {
                        Icon(Icons.Filled.DeveloperMode, contentDescription = stringResource(R.string.ult_huawei_dev_studio))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = palette.background,
                    titleContentColor = palette.onSurface,
                    navigationIconContentColor = palette.onSurface,
                    actionIconContentColor = palette.onSurface,
                ),
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = palette.background,
                contentColor = palette.primary,
            ) {
                tabs.forEachIndexed { i, title ->
                    Tab(selected = selectedTab == i, onClick = { selectedTab = i }, text = { Text(title, maxLines = 1) })
                }
            }
            when (selectedTab) {
                0 -> MapSyncTab(
                    device = device,
                    maps = maps,
                    activeMap = activeMap,
                    latText = latText,
                    lonText = lonText,
                    zoom = zoom,
                    nvg = nvg,
                    autoReply = autoReply,
                    previewBitmap = previewBitmap,
                    previewInfo = previewInfo,
                    statusText = statusText,
                    onLatChange = { latText = it },
                    onLonChange = { lonText = it },
                    onZoomChange = {
                        zoom = it
                        TactixStore.setDefaultZoom(context, it)
                    },
                    onNvgChange = {
                        nvg = it
                        TactixStore.setNightVision(context, it)
                    },
                    onAutoReplyChange = {
                        autoReply = it
                        TactixStore.setAutoTileReply(context, it)
                    },
                    onPickMap = { importMapLauncher.launch(arrayOf("*/*")) },
                    onSelectMap = { TactixStore.setActiveMapFileName(context, it.name) },
                    onDeleteMap = { TactixStore.deleteMap(context, it.name) },
                    onPushTile = {
                        val lat = latText.toDoubleOrNull() ?: initLat
                        val lon = lonText.toDoubleOrNull() ?: initLon
                        TactixStore.setLastCenter(context, lat, lon)
                        LocalBroadcastManager.getInstance(context).sendBroadcast(
                            Intent(HuaweiDevEvents.CMD_TACTIX_PUSH_TILE).apply {
                                putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, device.address)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_LAT, lat)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_LON, lon)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_ZOOM, zoom)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_NVG, nvg)
                            },
                        )
                        Toast.makeText(context, "Sending tile to watch…", Toast.LENGTH_SHORT).show()
                    },
                    onPushPack = {
                        val lat = latText.toDoubleOrNull() ?: initLat
                        val lon = lonText.toDoubleOrNull() ?: initLon
                        TactixStore.setLastCenter(context, lat, lon)
                        LocalBroadcastManager.getInstance(context).sendBroadcast(
                            Intent(HuaweiDevEvents.CMD_TACTIX_PUSH_PACK).apply {
                                putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, device.address)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_LAT, lat)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_LON, lon)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_ZOOM, zoom)
                                putExtra(HuaweiDevEvents.EXTRA_TACTIX_NVG, nvg)
                            },
                        )
                        Toast.makeText(context, "Sending 3×3 offline pack…", Toast.LENGTH_SHORT).show()
                    },
                )
                1 -> AlpineQuestTab(
                    device = device,
                    waypoints = waypoints,
                    tracks = tracks,
                    defaultLat = latText.toDoubleOrNull() ?: initLat,
                    defaultLon = lonText.toDoubleOrNull() ?: initLon,
                    onImportGeo = { importGeoLauncher.launch(arrayOf("*/*")) },
                    onCenterMap = { lat, lon ->
                        latText = String.format(Locale.US, "%.5f", lat)
                        lonText = String.format(Locale.US, "%.5f", lon)
                        selectedTab = 0
                    },
                    onSyncWaypoints = {
                        LocalBroadcastManager.getInstance(context).sendBroadcast(
                            Intent(HuaweiDevEvents.CMD_TACTIX_SYNC_WPS).apply {
                                putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, device.address)
                            },
                        )
                        Toast.makeText(context, "Syncing waypoints to watch…", Toast.LENGTH_SHORT).show()
                    },
                )
                else -> WatchLinkTab(device = device, statusText = statusText)
            }
        }
    }
}

@Composable
private fun MapSyncTab(
    device: GBDevice,
    maps: List<File>,
    activeMap: File?,
    latText: String,
    lonText: String,
    zoom: Int,
    nvg: Boolean,
    autoReply: Boolean,
    previewBitmap: ImageBitmap?,
    previewInfo: String,
    statusText: String,
    onLatChange: (String) -> Unit,
    onLonChange: (String) -> Unit,
    onZoomChange: (Int) -> Unit,
    onNvgChange: (Boolean) -> Unit,
    onAutoReplyChange: (Boolean) -> Unit,
    onPickMap: () -> Unit,
    onSelectMap: (File) -> Unit,
    onDeleteMap: (File) -> Unit,
    onPushTile: () -> Unit,
    onPushPack: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "preview_card") {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Watch tile preview",
                            modifier = Modifier.size(120.dp).clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Watch Tile Preview", style = MaterialTheme.typography.titleMedium, color = palette.onSurface)
                        Text(previewInfo.ifBlank { "Rendering…" }, style = MaterialTheme.typography.bodySmall, color = palette.primary)
                        Text(
                            activeMap?.name ?: "Grid mode (import .aqm / .mbtiles)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (statusText.isNotBlank()) {
                            Text(statusText, style = MaterialTheme.typography.bodySmall, color = palette.secondary, maxLines = 2)
                        }
                    }
                }
            }
        }

        item(key = "controls_card") {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = latText,
                            onValueChange = onLatChange,
                            label = { Text("Lat") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = lonText,
                            onValueChange = onLonChange,
                            label = { Text("Lon") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text("Zoom: $zoom", style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    Slider(
                        value = zoom.toFloat(),
                        onValueChange = { onZoomChange(it.toInt()) },
                        valueRange = 6f..18f,
                        steps = 11,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Red-Shift NVG filter", color = palette.onSurface)
                        Switch(checked = nvg, onCheckedChange = onNvgChange)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-serve watch tile requests", color = palette.onSurface)
                        Switch(checked = autoReply, onCheckedChange = onAutoReplyChange)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onPushTile, enabled = device.isInitialized, modifier = Modifier.weight(1f)) {
                            Text("Push Tile")
                        }
                        OutlinedButton(onClick = onPushPack, enabled = device.isInitialized, modifier = Modifier.weight(1f)) {
                            Text("Push 3×3 Pack")
                        }
                    }
                }
            }
        }

        item(key = "maps_header") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Custom Maps (.aqm / .mbtiles / .sqlitedb)", style = MaterialTheme.typography.titleSmall, color = palette.onSurface)
                TextButton(onClick = onPickMap) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.size(4.dp))
                    Text("Import")
                }
            }
        }

        if (maps.isEmpty()) {
            item(key = "maps_none") {
                Text(
                    "Import an AlpineQuest .aqm, .mbtiles, or .sqlitedb offline map to push raster tiles to the GT 5 Pro.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
            }
        } else {
            items(maps, key = { it.name }) { file ->
                val isSelected = activeMap?.name == file.name
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) palette.surfaceHigh else palette.surfaceContainer, RoundedCornerShape(14.dp))
                        .clickable { onSelectMap(file) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Map, null, tint = if (isSelected) palette.primary else palette.onSurfaceVariant)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(file.name, style = MaterialTheme.typography.bodyMedium, color = palette.onSurface, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                        Text(Formatter.formatShortFileSize(context, file.length()), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDeleteMap(file) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlpineQuestTab(
    device: GBDevice,
    waypoints: List<TactixWaypoint>,
    tracks: List<TactixTrack>,
    defaultLat: Double,
    defaultLon: Double,
    onImportGeo: () -> Unit,
    onCenterMap: (Double, Double) -> Unit,
    onSyncWaypoints: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    val aqPkg = remember { AlpineQuestLauncher.findInstalledPackage(context) }
    var showAddWp by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "aq_status") {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (aqPkg != null) "AlpineQuest detected: $aqPkg" else "AlpineQuest not detected (standard GPX/geo chooser active)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (aqPkg != null) palette.primary else palette.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onImportGeo, modifier = Modifier.weight(1f)) {
                            Text("Import GPX/KML")
                        }
                        OutlinedButton(onClick = { showAddWp = true }, modifier = Modifier.weight(1f)) {
                            Text("Add Waypoint")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onSyncWaypoints, enabled = device.isInitialized, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Sync, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Sync WPs → Watch")
                        }
                        OutlinedButton(
                            onClick = {
                                val f = TactixStore.exportWaypointsGpx(context)
                                AlpineQuestLauncher.openGpxFile(context, f)
                            },
                            enabled = waypoints.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Open in AQ")
                        }
                    }
                }
            }
        }

        item(key = "wps_header") {
            Text("Waypoints (${waypoints.size})", style = MaterialTheme.typography.titleSmall, color = palette.onSurface)
        }
        if (waypoints.isEmpty()) {
            item(key = "wps_empty") {
                Text("Drop a waypoint on the watch or import GPX/KML from AlpineQuest.", style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
            }
        } else {
            items(waypoints, key = { "wp:${it.id}" }) { wp ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceContainer, RoundedCornerShape(14.dp))
                        .clickable { onCenterMap(wp.lat, wp.lon) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${wp.name} · ${wp.source}", style = MaterialTheme.typography.bodyMedium, color = palette.onSurface, fontWeight = FontWeight.SemiBold)
                        Text(TactixGeoMath.toMgrs(wp.lat, wp.lon, 4), style = MaterialTheme.typography.bodySmall, color = palette.primary, fontFamily = FontFamily.Monospace)
                        Text(String.format(Locale.US, "%.5f, %.5f · %.0fm", wp.lat, wp.lon, wp.ele), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    }
                    IconButton(onClick = { AlpineQuestLauncher.openLocation(context, wp.lat, wp.lon, wp.name) }) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = "Open in AlpineQuest", tint = palette.primary)
                    }
                    IconButton(onClick = { TactixStore.deleteWaypoint(context, wp.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.error)
                    }
                }
            }
        }

        item(key = "trks_header") {
            Text("Tracks (${tracks.size})", style = MaterialTheme.typography.titleSmall, color = palette.onSurface, modifier = Modifier.padding(top = 6.dp))
        }
        items(tracks, key = { "trk:${it.fileName}" }) { trk ->
            val file = File(TactixStore.tracksDir(context), trk.fileName)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(palette.surfaceContainer, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Route, null, tint = palette.secondary, modifier = Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(trk.name, style = MaterialTheme.typography.bodyMedium, color = palette.onSurface, fontWeight = FontWeight.SemiBold)
                    Text("${trk.points.size} pts · ${trk.fileName}", style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                }
                TextButton(
                    onClick = {
                        if (device.isInitialized && file.isFile) {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.screenshot_provider", file)
                            context.startActivity(UltimateInstallActivity.forUri(context, uri, device))
                        }
                    },
                    enabled = device.isInitialized,
                ) { Text("Native") }
                IconButton(onClick = { if (file.isFile) AlpineQuestLauncher.openGpxFile(context, file) }) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = "Open in AlpineQuest", tint = palette.primary)
                }
                IconButton(onClick = { TactixStore.deleteTrack(context, trk.fileName) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.error)
                }
            }
        }
    }

    if (showAddWp) {
        var name by remember { mutableStateOf("WP-${waypoints.size + 1}") }
        var lat by remember { mutableStateOf(String.format(Locale.US, "%.5f", defaultLat)) }
        var lon by remember { mutableStateOf(String.format(Locale.US, "%.5f", defaultLon)) }
        AlertDialog(
            onDismissRequest = { showAddWp = false },
            title = { Text("Add Waypoint") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text("Latitude") }, singleLine = true)
                    OutlinedTextField(value = lon, onValueChange = { lon = it }, label = { Text("Longitude") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val la = lat.toDoubleOrNull()
                    val lo = lon.toDoubleOrNull()
                    if (la != null && lo != null) {
                        TactixStore.addWaypoint(
                            context,
                            TactixWaypoint("p_${System.currentTimeMillis()}", name.ifBlank { "WP" }, la, lo, 0.0, System.currentTimeMillis(), "phone"),
                        )
                        showAddWp = false
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddWp = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun WatchLinkTab(device: GBDevice, statusText: String) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    var bundleId by remember { mutableStateOf(TactixStore.getWatchBundleId(context)) }
    val watchState = remember { HuaweiDeviceStateManager.get(device) }
    val devUdid = watchState?.developerUdid.orEmpty()

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "bundle_card") {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tactix Watch App Bundle ID", style = MaterialTheme.typography.titleMedium, color = palette.onSurface)
                    OutlinedTextField(
                        value = bundleId,
                        onValueChange = { bundleId = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            TactixStore.setWatchBundleId(context, bundleId)
                            Toast.makeText(context, "Saved bundle ID", Toast.LENGTH_SHORT).show()
                        }) { Text("Save") }
                        OutlinedButton(
                            onClick = {
                                LocalBroadcastManager.getInstance(context).sendBroadcast(
                                    Intent(HuaweiDevEvents.CMD_P2P_PING).apply {
                                        putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, device.address)
                                        putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, bundleId.trim())
                                    },
                                )
                                Toast.makeText(context, "Pinging watch app…", Toast.LENGTH_SHORT).show()
                            },
                            enabled = device.isInitialized,
                        ) { Text("Ping Watch") }
                    }
                    if (statusText.isNotBlank()) {
                        Text("Last status: $statusText", style = MaterialTheme.typography.bodySmall, color = palette.secondary)
                    }
                }
            }
        }
        item(key = "signing_card") {
            Card(shape = CardShape, colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("One-Time AppGallery Connect Setup", style = MaterialTheme.typography.titleMedium, color = palette.onSurface)
                    Text(
                        "1. Upload tactix.csr from /root/.huawei-signing/ as a Debug Certificate.\n" +
                            "2. Add Sports watch device with the Developer UDID below.\n" +
                            "3. Create app $bundleId and download the Debug .p7b profile.\n" +
                            "4. Sign unsigned.bin locally with sign-watch-bin.sh and install in Huawei Dev Studio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onSurfaceVariant,
                    )
                    if (devUdid.isNotBlank()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(devUdid, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = palette.primary, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Developer UDID", devUdid))
                                Toast.makeText(context, R.string.ult_huawei_copied, Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.ult_huawei_copy))
                            }
                        }
                    }
                    Button(onClick = { context.startActivity(UltimateHuaweiDevActivity.intent(context, device)) }) {
                        Text("Open Huawei Dev & P2P Studio")
                    }
                }
            }
        }
    }
}
