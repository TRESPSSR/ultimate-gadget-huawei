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
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.appmanager.AbstractAppManagerFragment
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.CardShape
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.LocalUltimatePalette
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.SectionLabelStyle
import nodomain.freeyourgadget.gadgetbridge.activities.ultimate.theme.UltimateTheme
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiBinAppParser
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiDeviceStateManager
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiCustomAppRegistry
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiPlayBridge
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiStoreCatalog
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.impl.GBDeviceApp
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiWatchfaceManager
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UltimateHuaweiDevActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val device = intent.getParcelableExtra<GBDevice>(GBDevice.EXTRA_DEVICE)
        if (device == null) {
            finish()
            return
        }
        setContent {
            UltimateTheme {
                HuaweiDevStudioScreen(device = device, onBack = { finish() })
            }
        }
    }

    companion object {
        fun intent(context: Context, device: GBDevice): Intent =
            Intent(context, UltimateHuaweiDevActivity::class.java).apply {
                putExtra(GBDevice.EXTRA_DEVICE, device)
            }
    }
}

private data class BinPreflight(
    val uri: Uri,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val vendor: String,
    val profileType: String,
    val wearEngineFingerprint: String,
    val allowedUdids: List<String>,
    val hasSmallIcon: Boolean,
    val hasSignatureTrailer: Boolean,
    val matchesSecurityUdid: Boolean,
    val matchesDeveloperUdid: Boolean,
)

private data class InstallStatusUi(
    val source: String = "",
    val packageName: String = "",
    val phase: String = "",
    val statusCode: Int = 0,
    val progress: Int = -1,
    val message: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HuaweiDevStudioScreen(device: GBDevice, onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var stateTick by remember { mutableIntStateOf(0) }
    var logTick by remember { mutableIntStateOf(0) }
    var appsTick by remember { mutableIntStateOf(0) }
    var installStatus by remember { mutableStateOf<InstallStatusUi?>(null) }
    var serverRunning by remember { mutableStateOf(HuaweiPlayBridge.isLocalServerRunning()) }
    var serverStatusMsg by remember { mutableStateOf("") }
    var userWatchfaces by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var consoleTargetPkg by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    GBDevice.ACTION_DEVICE_CHANGED -> stateTick++
                    HuaweiDevEvents.ACTION_P2P_LOG_UPDATED -> logTick++
                    HuaweiDevEvents.ACTION_LOCAL_SERVER_STATUS -> {
                        serverRunning = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_SUCCESS, false)
                        serverStatusMsg = intent.getStringExtra(HuaweiDevEvents.EXTRA_MESSAGE).orEmpty()
                    }
                    HuaweiDevEvents.ACTION_INSTALL_STATUS,
                    HuaweiDevEvents.ACTION_DEV_ASSIST_STATUS,
                    -> {
                        val source = if (intent.action == HuaweiDevEvents.ACTION_DEV_ASSIST_STATUS) "DevEco P2P" else "Standard 0x28"
                        installStatus = InstallStatusUi(
                            source = source,
                            packageName = intent.getStringExtra(HuaweiDevEvents.EXTRA_PACKAGE_NAME).orEmpty(),
                            phase = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHASE).orEmpty(),
                            statusCode = intent.getIntExtra(HuaweiDevEvents.EXTRA_STATUS_CODE, 0),
                            progress = intent.getIntExtra(HuaweiDevEvents.EXTRA_PROGRESS, -1),
                            message = intent.getStringExtra(HuaweiDevEvents.EXTRA_MESSAGE).orEmpty(),
                        )
                        appsTick++
                    }
                    AbstractAppManagerFragment.ACTION_REFRESH_APPLIST -> {
                        val parcelables: Array<out Parcelable>? =
                            intent.getParcelableArrayExtra(AbstractAppManagerFragment.EXTRA_APP_LIST)
                        if (parcelables != null) {
                            userWatchfaces = parcelables
                                .filterIsInstance<GBDeviceApp>()
                                .filter { it.type == GBDeviceApp.Type.WATCHFACE }
                                .mapNotNull { app ->
                                    val id = runCatching { HuaweiWatchfaceManager.toWatchfaceId(app.uuid) }.getOrNull()
                                    if (id.isNullOrBlank()) null else (id to (app.name ?: id))
                                }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(GBDevice.ACTION_DEVICE_CHANGED)
            addAction(HuaweiDevEvents.ACTION_INSTALL_STATUS)
            addAction(HuaweiDevEvents.ACTION_DEV_ASSIST_STATUS)
            addAction(HuaweiDevEvents.ACTION_P2P_LOG_UPDATED)
            addAction(HuaweiDevEvents.ACTION_LOCAL_SERVER_STATUS)
            addAction(AbstractAppManagerFragment.ACTION_REFRESH_APPLIST)
        }
        val lbm = LocalBroadcastManager.getInstance(context)
        lbm.registerReceiver(receiver, filter)
        runCatching { GBApplication.deviceService(device).onAppInfoReq() }
        onDispose { lbm.unregisterReceiver(receiver) }
    }

    val watchState = remember(stateTick) { HuaweiDeviceStateManager.get(device) }
    val registeredApps = remember(appsTick, logTick) { HuaweiCustomAppRegistry.getApps(context) }
    val logs = remember(logTick) { HuaweiCustomAppRegistry.getLogs(0L).asReversed() }

    val tabTitles = listOf(
        stringResource(R.string.ult_huawei_tab_identity),
        stringResource(R.string.ult_huawei_tab_install),
        stringResource(R.string.ult_huawei_tab_apps),
        stringResource(R.string.ult_huawei_tab_console),
    )

    Scaffold(
        containerColor = palette.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.ult_huawei_dev_studio),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ult_back))
                    }
                },
                actions = {
                    IconButton(onClick = { context.startActivity(UltimateTactixActivity.intent(context, device)) }) {
                        Icon(Icons.Filled.Explore, contentDescription = stringResource(R.string.ult_tactix_title))
                    }
                    IconButton(onClick = {
                        stateTick++
                        appsTick++
                        logTick++
                        runCatching { GBApplication.deviceService(device).onAppInfoReq() }
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.ult_refresh))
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
                tabTitles.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }

            when (selectedTab) {
                0 -> IdentityAndBridgeTab(
                    device = device,
                    model = watchState.productModel.orEmpty(),
                    firmware = watchState.softwareVersion.orEmpty(),
                    serial = watchState.serialNumber.orEmpty(),
                    negMac = watchState.negotiationMac.orEmpty(),
                    securityUdid = watchState.securityUdid.orEmpty(),
                    developerUdid = watchState.developerUdid.orEmpty(),
                    serverRunning = serverRunning,
                    serverStatusMsg = serverStatusMsg,
                )
                1 -> InstallAndStoreTab(
                    device = device,
                    securityUdid = watchState.securityUdid.orEmpty(),
                    developerUdid = watchState.developerUdid.orEmpty(),
                    installStatus = installStatus,
                    userWatchfaces = userWatchfaces,
                    registeredApps = registeredApps,
                    scope = scope,
                    onRefreshApps = { appsTick++ },
                )
                2 -> P2PAppsTab(
                    device = device,
                    apps = registeredApps,
                    scope = scope,
                    onAppsChanged = { appsTick++ },
                    onOpenInConsole = { pkg ->
                        consoleTargetPkg = pkg
                        selectedTab = 3
                    },
                )
                3 -> ConsoleTab(
                    device = device,
                    apps = registeredApps,
                    logs = logs,
                    selectedPkg = consoleTargetPkg,
                    onSelectPkg = { consoleTargetPkg = it },
                    onLogsCleared = { logTick++ },
                )
            }
        }
    }
}

@Composable
private fun IdentityAndBridgeTab(
    device: GBDevice,
    model: String,
    firmware: String,
    serial: String,
    negMac: String,
    securityUdid: String,
    developerUdid: String,
    serverRunning: Boolean,
    serverStatusMsg: String,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current

    var revealUdid by remember { mutableStateOf(false) }
    var revealToken by remember { mutableStateOf(false) }
    var phonePkg by remember { mutableStateOf(HuaweiCustomAppRegistry.getDefaultPhonePackage(context)) }
    var phoneFp by remember { mutableStateOf(HuaweiCustomAppRegistry.getDefaultPhoneFingerprint(context)) }
    var intentApiEnabled by remember { mutableStateOf(HuaweiCustomAppRegistry.isIntentApiEnabled(context)) }
    var autoDiscoverEnabled by remember { mutableStateOf(HuaweiCustomAppRegistry.isAutoDiscoverEnabled(context)) }
    var localServerEnabled by remember { mutableStateOf(HuaweiCustomAppRegistry.isLocalServerEnabled(context)) }
    var portText by remember { mutableStateOf(HuaweiCustomAppRegistry.getLocalServerPort(context).toString()) }
    var token by remember { mutableStateOf(HuaweiCustomAppRegistry.getOrCreateLocalServerToken(context)) }

    val hasMismatch = securityUdid.isNotEmpty() &&
        developerUdid.isNotEmpty() &&
        !securityUdid.equals(developerUdid, ignoreCase = true)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(title = "Watch Identity") {
                InfoRow("Device", device.name ?: device.address)
                InfoRow("Model", model.ifBlank { "—" })
                InfoRow("Firmware", firmware.ifBlank { "—" })
                InfoRow("Serial", serial.ifBlank { "—" })
                InfoRow("Negotiation MAC", negMac.ifBlank { device.address ?: "—" })
                Spacer(Modifier.height(6.dp))
                SecretRow(
                    label = "Security UDID (0x01/0x33)",
                    value = securityUdid.ifBlank { "Not received yet (reconnect watch)" },
                    revealed = revealUdid,
                    copyable = securityUdid.isNotEmpty(),
                    onToggle = { revealUdid = !revealUdid },
                    onCopy = { copyText(context, "Security UDID", securityUdid) },
                )
                SecretRow(
                    label = "Developer UDID (SHA-256(SN+MAC))",
                    value = developerUdid.ifBlank { "Need serial + MAC" },
                    revealed = revealUdid,
                    copyable = developerUdid.isNotEmpty(),
                    onToggle = { revealUdid = !revealUdid },
                    onCopy = { copyText(context, "Developer UDID", developerUdid) },
                )
                if (hasMismatch) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = palette.error, modifier = Modifier.size(18.dp))
                        Text(
                            "Security UDID and Developer UDID differ. On HarmonyOS 5/6+ watches (including GT 5 Pro), put the Developer UDID in your debug .p7b profile.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.error,
                        )
                    }
                }
            }
        }

        item {
            SectionCard(title = "Phone P2P Identity") {
                OutlinedTextField(
                    value = phonePkg,
                    onValueChange = { phonePkg = it },
                    label = { Text("Phone Package") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phoneFp,
                    onValueChange = { phoneFp = it },
                    label = { Text("Phone Fingerprint") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Button(onClick = {
                        HuaweiCustomAppRegistry.setDefaultPhonePackage(context, phonePkg)
                        HuaweiCustomAppRegistry.setDefaultPhoneFingerprint(context, phoneFp)
                        toast(context, "Saved phone P2P identity")
                    }) { Text("Save") }
                    OutlinedButton(onClick = {
                        phonePkg = context.packageName
                        phoneFp = HuaweiCustomAppRegistry.DEFAULT_PHONE_FINGERPRINT
                        HuaweiCustomAppRegistry.setDefaultPhonePackage(context, phonePkg)
                        HuaweiCustomAppRegistry.setDefaultPhoneFingerprint(context, phoneFp)
                        toast(context, "Reset to default")
                    }) { Text("Reset Default") }
                    OutlinedButton(onClick = {
                        val snippet = "const PHONE_PACKAGE = '${phonePkg.trim()}';\nconst PHONE_FINGERPRINT = '${phoneFp.trim()}';"
                        copyText(context, "bridge.js constants", snippet)
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy bridge.js")
                    }
                }
            }
        }

        item {
            SectionCard(title = "P2P Discovery & Intent API") {
                ToggleRow(
                    label = "Auto-discover watch apps",
                    checked = autoDiscoverEnabled,
                    onCheckedChange = {
                        autoDiscoverEnabled = it
                        HuaweiCustomAppRegistry.setAutoDiscoverEnabled(context, it)
                    },
                )
                ToggleRow(
                    label = "Enable external Intent API (opt-in)",
                    checked = intentApiEnabled,
                    onCheckedChange = {
                        intentApiEnabled = it
                        HuaweiCustomAppRegistry.setIntentApiEnabled(context, it)
                    },
                )
                Text(
                    "When enabled, other Android apps or Termux can send/receive HUAWEI_P2P_* broadcasts while Gadgetbridge runs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    val adbCmd = "adb shell am broadcast -a ${HuaweiDevEvents.ACTION_EXT_P2P_SEND} " +
                        "--es watch_package com.example.watchapp " +
                        "--es data '{\"cmd\":\"ping\"}'"
                    copyText(context, "adb broadcast snippet", adbCmd)
                }) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy adb broadcast")
                }
            }
        }

        item {
            SectionCard(title = "Localhost HTTP / SSE Bridge (127.0.0.1)") {
                if (!HuaweiPlayBridge.isNetworkSupported) {
                    Text(
                        "Mainline is strictly offline (no INTERNET permission). Install the Play flavor to enable the loopback HTTP/SSE bridge on 127.0.0.1.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onSurfaceVariant,
                    )
                } else {
                    ToggleRow(
                        label = "Enable loopback server",
                        checked = localServerEnabled,
                        onCheckedChange = { enabled ->
                            localServerEnabled = enabled
                            val port = portText.toIntOrNull() ?: HuaweiCustomAppRegistry.DEFAULT_LOCAL_SERVER_PORT
                            HuaweiCustomAppRegistry.setLocalServerPort(context, port)
                            HuaweiCustomAppRegistry.setLocalServerEnabled(context, enabled)
                            sendLocalCommand(context, HuaweiDevEvents.CMD_LOCAL_SERVER_REFRESH, device)
                        },
                    )
                    Text(
                        text = buildString {
                            append(if (serverRunning) "Status: Running" else "Status: Stopped")
                            if (serverStatusMsg.isNotBlank()) append(" — ").append(serverStatusMsg)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (serverRunning) palette.primary else palette.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text("Port (1024–65535)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    SecretRow(
                        label = "Bearer Token",
                        value = token,
                        revealed = revealToken,
                        copyable = token.isNotEmpty(),
                        onToggle = { revealToken = !revealToken },
                        onCopy = { copyText(context, "Bridge token", token) },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        Button(onClick = {
                            val parsed = portText.toIntOrNull() ?: HuaweiCustomAppRegistry.DEFAULT_LOCAL_SERVER_PORT
                            val validPort = if (parsed in 1024..65535) parsed else HuaweiCustomAppRegistry.DEFAULT_LOCAL_SERVER_PORT
                            portText = validPort.toString()
                            HuaweiCustomAppRegistry.setLocalServerPort(context, validPort)
                            sendLocalCommand(context, HuaweiDevEvents.CMD_LOCAL_SERVER_REFRESH, device)
                            toast(context, "Applied port $validPort")
                        }) { Text("Save & Apply") }
                        OutlinedButton(onClick = {
                            token = HuaweiCustomAppRegistry.regenerateLocalServerToken(context)
                            sendLocalCommand(context, HuaweiDevEvents.CMD_LOCAL_SERVER_REFRESH, device)
                            toast(context, "Regenerated bearer token")
                        }) { Text("Regenerate") }
                        OutlinedButton(onClick = {
                            val port = portText.toIntOrNull() ?: HuaweiCustomAppRegistry.DEFAULT_LOCAL_SERVER_PORT
                            val curl = "curl -H \"Authorization: Bearer \$BRIDGE_TOKEN\" http://127.0.0.1:$port/v1/status"
                            copyText(context, "curl snippet", curl)
                        }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy curl")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstallAndStoreTab(
    device: GBDevice,
    securityUdid: String,
    developerUdid: String,
    installStatus: InstallStatusUi?,
    userWatchfaces: List<Pair<String, String>>,
    registeredApps: List<HuaweiCustomAppRegistry.CustomWatchApp>,
    scope: kotlinx.coroutines.CoroutineScope,
    onRefreshApps: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current

    var preflight by remember { mutableStateOf<BinPreflight?>(null) }
    var parseError by remember { mutableStateOf("") }
    var selectedOverwrite by remember { mutableStateOf("") }
    var manualOverwrite by remember { mutableStateOf("") }
    var storeUrl by remember { mutableStateOf(HuaweiCustomAppRegistry.getStoreUrl(context)) }
    var catalog by remember { mutableStateOf<List<HuaweiStoreCatalog.HuaweiStoreApp>>(emptyList()) }
    var storeMessage by remember { mutableStateOf("") }
    var storeBusy by remember { mutableStateOf(false) }
    var uninstallPkg by remember { mutableStateOf("") }

    fun inspectUri(uri: Uri) {
        parseError = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Cannot open file stream")
                    val parser = HuaweiBinAppParser()
                    parser.parseData(bytes)
                    BinPreflight(
                        uri = uri,
                        appName = parser.appName ?: parser.packageName.orEmpty(),
                        packageName = parser.packageName.orEmpty(),
                        versionName = parser.versionName.orEmpty(),
                        versionCode = parser.versionCode,
                        vendor = parser.vendor.orEmpty(),
                        profileType = parser.profileType.orEmpty(),
                        wearEngineFingerprint = parser.wearEngineFingerprint.orEmpty(),
                        allowedUdids = parser.allowedUdids ?: emptyList(),
                        hasSmallIcon = parser.hasSmallIcon(),
                        hasSignatureTrailer = parser.hasSignatureTrailer(),
                        matchesSecurityUdid = securityUdid.isNotEmpty() && parser.isUdidAllowed(securityUdid),
                        matchesDeveloperUdid = developerUdid.isNotEmpty() && parser.isUdidAllowed(developerUdid),
                    )
                }
            }
            result.onSuccess { preflight = it }
                .onFailure {
                    preflight = null
                    parseError = it.message ?: "Failed to parse .bin"
                }
        }
    }

    val binPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            inspectUri(uri)
        }
    }

    val hwtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val target = manualOverwrite.trim().ifEmpty { selectedOverwrite.trim() }
            if (target.isEmpty()) {
                toast(context, "Select or enter a watchface filename to overwrite")
                return@rememberLauncherForActivityResult
            }
            sendLocalCommand(context, HuaweiDevEvents.CMD_WATCHFACE_OVERWRITE_INSTALL, device) {
                putExtra(HuaweiDevEvents.EXTRA_FILE_URI, uri.toString())
                putExtra(HuaweiDevEvents.EXTRA_WATCHFACE_OVERWRITE_NAME, target)
            }
            toast(context, "Queued watchface overwrite: $target")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (installStatus != null) {
            item {
                SectionCard(title = "Live Install Status (${installStatus.source})") {
                    Text(
                        "${installStatus.phase} ${if (installStatus.packageName.isNotBlank()) "— ${installStatus.packageName}" else ""} (code ${installStatus.statusCode})",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (installStatus.progress in 0..100) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { installStatus.progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (installStatus.message.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(installStatus.message, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            SectionCard(title = "Local .bin Pre-Flight & Installer") {
                Button(onClick = { binPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.ult_huawei_pick_bin))
                }
                if (parseError.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(parseError, style = MaterialTheme.typography.bodySmall, color = palette.error)
                }
                preflight?.let { info ->
                    Spacer(Modifier.height(10.dp))
                    InfoRow("App Name", info.appName.ifBlank { "—" })
                    InfoRow("Package", info.packageName.ifBlank { "—" })
                    InfoRow("Version", "${info.versionName.ifBlank { "—" }} (code ${info.versionCode})")
                    InfoRow("Vendor", info.vendor.ifBlank { "—" })
                    InfoRow("Profile Type", info.profileType.ifBlank { "—" })
                    InfoRow("icon_small", if (info.hasSmallIcon) "Present" else "Missing")
                    InfoRow("Signature Trailer", if (info.hasSignatureTrailer) "Valid header" else "Missing")
                    val udidLabel = when {
                        info.allowedUdids.isEmpty() -> "No device-ids in profile"
                        info.matchesDeveloperUdid -> "Matches Developer UDID"
                        info.matchesSecurityUdid -> "Matches Security UDID"
                        developerUdid.isEmpty() && securityUdid.isEmpty() -> "${info.allowedUdids.size} UDID(s) listed (watch UDID unknown)"
                        else -> "Mismatch vs connected watch (${info.allowedUdids.size} listed)"
                    }
                    InfoRow("UDID Check", udidLabel)
                    if (info.wearEngineFingerprint.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "FP: ${info.wearEngineFingerprint}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { copyText(context, "Wear Engine fingerprint", info.wearEngineFingerprint) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.ult_huawei_copy), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        Button(onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_STANDARD_APP_INSTALL, device) {
                                putExtra(HuaweiDevEvents.EXTRA_FILE_URI, info.uri.toString())
                            }
                            toast(context, "Queued standard 0x28 install")
                        }) { Text(stringResource(R.string.ult_huawei_install_standard)) }
                        OutlinedButton(onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_DEV_ASSIST_INSTALL, device) {
                                putExtra(HuaweiDevEvents.EXTRA_FILE_URI, info.uri.toString())
                            }
                            toast(context, "Queued DevEco P2P install")
                        }) { Text(stringResource(R.string.ult_huawei_install_devassist)) }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Watchface Overwrite (HarmonyOS 6+)") {
                Text(
                    "Overwrites an existing user watchface slot instead of creating a new one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
                if (userWatchfaces.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        userWatchfaces.forEach { (id, name) ->
                            FilterChip(
                                selected = selectedOverwrite == id,
                                onClick = {
                                    selectedOverwrite = id
                                    manualOverwrite = id
                                },
                                label = { Text(name) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = manualOverwrite,
                    onValueChange = { manualOverwrite = it },
                    label = { Text("Target watchface filename") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { hwtPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.ult_huawei_pick_hwt_overwrite))
                }
            }
        }

        item {
            SectionCard(title = "Custom JSON App Store") {
                Text(
                    if (HuaweiPlayBridge.isNetworkSupported) {
                        "Supports https://, http://, file://, and content:// index.json catalogs with SHA-256 verification."
                    } else {
                        "Mainline is offline: use file:// or content:// index.json catalogs. HTTP(S) requires the Play flavor."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = storeUrl,
                    onValueChange = { storeUrl = it },
                    label = { Text("Catalog URL (index.json)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !storeBusy && storeUrl.isNotBlank(),
                    onClick = {
                        storeBusy = true
                        storeMessage = "Loading catalog…"
                        HuaweiCustomAppRegistry.setStoreUrl(context, storeUrl)
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                runCatching { HuaweiStoreCatalog.fetchCatalog(context, storeUrl) }
                            }
                            storeBusy = false
                            res.onSuccess {
                                catalog = it
                                storeMessage = "Loaded ${it.size} app(s)"
                            }.onFailure {
                                catalog = emptyList()
                                storeMessage = it.message ?: "Failed to load catalog"
                            }
                        }
                    },
                ) { Text(stringResource(R.string.ult_huawei_load_catalog)) }
                if (storeMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(storeMessage, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                }
                catalog.forEach { app ->
                    Spacer(Modifier.height(8.dp))
                    Card(
                        shape = CardShape,
                        colors = CardDefaults.cardColors(containerColor = palette.surfaceHighest),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${app.name} (${app.versionName.ifBlank { "v?" }})", style = MaterialTheme.typography.titleSmall)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                            if (app.description.isNotBlank()) {
                                Text(app.description, style = MaterialTheme.typography.bodySmall)
                            }
                            OutlinedButton(
                                enabled = !storeBusy,
                                onClick = {
                                    storeBusy = true
                                    storeMessage = "Downloading ${app.name}…"
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching { HuaweiStoreCatalog.downloadApp(context, app) }
                                        }
                                        storeBusy = false
                                        res.onSuccess { file ->
                                            storeMessage = "Verified ${app.name} -> loaded in Pre-Flight"
                                            inspectUri(Uri.fromFile(file))
                                            onRefreshApps()
                                        }.onFailure {
                                            storeMessage = it.message ?: "Download failed"
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download & Pre-Flight")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Uninstall by Package Name") {
                if (registeredApps.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        registeredApps.forEach { app ->
                            FilterChip(
                                selected = uninstallPkg == app.watchPackage,
                                onClick = { uninstallPkg = app.watchPackage },
                                label = { Text(app.appName.ifBlank { app.watchPackage }) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedTextField(
                    value = uninstallPkg,
                    onValueChange = { uninstallPkg = it },
                    label = { Text("Package name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    OutlinedButton(
                        enabled = uninstallPkg.isNotBlank(),
                        onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_STANDARD_APP_UNINSTALL, device) {
                                putExtra(HuaweiDevEvents.EXTRA_PACKAGE_NAME, uninstallPkg.trim())
                            }
                            toast(context, "Sent standard 0x2A uninstall")
                        },
                    ) { Text(stringResource(R.string.ult_huawei_uninstall_standard)) }
                    OutlinedButton(
                        enabled = uninstallPkg.isNotBlank(),
                        onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_DEV_ASSIST_UNINSTALL, device) {
                                putExtra(HuaweiDevEvents.EXTRA_PACKAGE_NAME, uninstallPkg.trim())
                            }
                            toast(context, "Sent DevEco P2P uninstall")
                        },
                    ) { Text(stringResource(R.string.ult_huawei_uninstall_devassist)) }
                }
            }
        }
    }
}

@Composable
private fun P2PAppsTab(
    device: GBDevice,
    apps: List<HuaweiCustomAppRegistry.CustomWatchApp>,
    scope: kotlinx.coroutines.CoroutineScope,
    onAppsChanged: () -> Unit,
    onOpenInConsole: (String) -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    var showAddDialog by remember { mutableStateOf(false) }

    val importBinPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("Cannot open .bin")
                        val parser = HuaweiBinAppParser()
                        parser.parseData(bytes)
                        val pkg = parser.packageName ?: throw IllegalStateException("Missing package name")
                        HuaweiCustomAppRegistry.upsertApp(
                            context,
                            HuaweiCustomAppRegistry.CustomWatchApp(
                                watchPackage = pkg,
                                watchFingerprint = parser.wearEngineFingerprint.orEmpty(),
                                appName = parser.appName.orEmpty(),
                                version = parser.versionName.orEmpty(),
                                lastSeenMs = System.currentTimeMillis(),
                            ),
                        )
                        pkg
                    }
                }
                res.onSuccess {
                    onAppsChanged()
                    toast(context, "Imported $it")
                }.onFailure {
                    toast(context, it.message ?: "Import failed")
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { importBinPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .bin")
                }
                OutlinedButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Manually")
                }
            }
        }

        if (apps.isEmpty()) {
            item {
                SectionCard(title = "No Registered P2P Apps") {
                    Text(
                        "Import a signed .bin, add an app manually, or send a P2P message from the watch with auto-discover enabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(apps, key = { it.watchPackage }) { app ->
                SectionCard(title = app.appName.ifBlank { app.watchPackage }) {
                    InfoRow("Package", app.watchPackage)
                    if (app.version.isNotBlank()) InfoRow("Version", app.version)
                    Text(
                        "Fingerprint: ${app.watchFingerprint.ifBlank { "—" }}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = palette.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        Button(onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_P2P_PING, device) {
                                putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, app.watchPackage)
                            }
                            toast(context, "Pinged ${app.watchPackage}")
                        }) { Text("Ping") }
                        OutlinedButton(onClick = { onOpenInConsole(app.watchPackage) }) {
                            Text("Console")
                        }
                        OutlinedButton(
                            enabled = app.watchFingerprint.isNotBlank(),
                            onClick = { copyText(context, "Watch fingerprint", app.watchFingerprint) },
                        ) { Text(stringResource(R.string.ult_huawei_copy)) }
                        IconButton(onClick = {
                            HuaweiCustomAppRegistry.removeApp(context, app.watchPackage)
                            onAppsChanged()
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.ult_delete), tint = palette.error)
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddCustomAppDialog(
            onDismiss = { showAddDialog = false },
            onSave = { newApp ->
                HuaweiCustomAppRegistry.upsertApp(context, newApp)
                showAddDialog = false
                onAppsChanged()
            },
        )
    }
}

@Composable
private fun AddCustomAppDialog(
    onDismiss: () -> Unit,
    onSave: (HuaweiCustomAppRegistry.CustomWatchApp) -> Unit,
) {
    var watchPkg by remember { mutableStateOf("") }
    var watchFp by remember { mutableStateOf("") }
    var appName by remember { mutableStateOf("") }
    var phonePkgOverride by remember { mutableStateOf("") }
    var phoneFpOverride by remember { mutableStateOf("") }
    var autoAck by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom Watch App") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(watchPkg, { watchPkg = it }, label = { Text("Watch package") }, singleLine = true)
                OutlinedTextField(watchFp, { watchFp = it }, label = { Text("Watch fingerprint") }, maxLines = 2)
                OutlinedTextField(appName, { appName = it }, label = { Text("Display name (optional)") }, singleLine = true)
                OutlinedTextField(phonePkgOverride, { phonePkgOverride = it }, label = { Text("Phone pkg override (optional)") }, singleLine = true)
                OutlinedTextField(phoneFpOverride, { phoneFpOverride = it }, label = { Text("Phone FP override (optional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoAck, onCheckedChange = { autoAck = it })
                    Text("Auto-ACK incoming messages/pings")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = watchPkg.isNotBlank(),
                onClick = {
                    onSave(
                        HuaweiCustomAppRegistry.CustomWatchApp(
                            watchPackage = watchPkg.trim(),
                            watchFingerprint = watchFp.trim(),
                            appName = appName.trim(),
                            phonePackageOverride = phonePkgOverride.trim(),
                            phoneFingerprintOverride = phoneFpOverride.trim(),
                            autoAck = autoAck,
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ult_cancel)) }
        },
    )
}

@Composable
private fun ConsoleTab(
    device: GBDevice,
    apps: List<HuaweiCustomAppRegistry.CustomWatchApp>,
    logs: List<HuaweiCustomAppRegistry.P2PLogEntry>,
    selectedPkg: String,
    onSelectPkg: (String) -> Unit,
    onLogsCleared: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalUltimatePalette.current
    var message by remember { mutableStateOf("{\"cmd\":\"hello\"}") }
    val byteCount = remember(message) { message.toByteArray(StandardCharsets.UTF_8).size }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.ROOT) }

    val sendFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && selectedPkg.isNotBlank()) {
            val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "payload.bin"
            sendLocalCommand(context, HuaweiDevEvents.CMD_P2P_SEND_FILE, device) {
                putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, selectedPkg.trim())
                putExtra(HuaweiDevEvents.EXTRA_FILE_URI, uri.toString())
                putExtra(HuaweiDevEvents.EXTRA_FILE_NAME, fileName)
            }
            toast(context, "Queued P2P file: $fileName")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(title = "Send Wear Engine (0x34) P2P") {
                if (apps.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        apps.forEach { app ->
                            FilterChip(
                                selected = selectedPkg == app.watchPackage,
                                onClick = { onSelectPkg(app.watchPackage) },
                                label = { Text(app.appName.ifBlank { app.watchPackage }) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedTextField(
                    value = selectedPkg,
                    onValueChange = onSelectPkg,
                    label = { Text("Target watch package") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Message / JSON payload ($byteCount B)") },
                    minLines = 2,
                    maxLines = 4,
                    isError = byteCount > 1000,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (byteCount > 1000) {
                    Text(
                        "Warning: Wear Engine messages over ~1000 bytes may fail on GT 5 Pro. Use Send File instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Button(
                        enabled = selectedPkg.isNotBlank(),
                        onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_P2P_SEND, device) {
                                putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, selectedPkg.trim())
                                putExtra(HuaweiDevEvents.EXTRA_DATA, message)
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send")
                    }
                    OutlinedButton(
                        enabled = selectedPkg.isNotBlank(),
                        onClick = {
                            sendLocalCommand(context, HuaweiDevEvents.CMD_P2P_PING, device) {
                                putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, selectedPkg.trim())
                            }
                        },
                    ) {
                        Icon(Icons.Filled.NetworkPing, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ping")
                    }
                    OutlinedButton(
                        enabled = selectedPkg.isNotBlank(),
                        onClick = { sendFilePicker.launch(arrayOf("*/*")) },
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send File")
                    }
                    TextButton(onClick = {
                        HuaweiCustomAppRegistry.clearLogs()
                        onLogsCleared()
                    }) { Text("Clear") }
                }
            }
        }

        item {
            Text(
                "Live Log (${logs.size})",
                style = SectionLabelStyle,
                color = palette.onSurfaceVariant,
            )
        }

        if (logs.isEmpty()) {
            item {
                Text(
                    "No P2P events recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
            }
        } else {
            items(logs, key = { it.id }) { entry ->
                Card(
                    shape = CardShape,
                    colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${timeFmt.format(Date(entry.timestampMs))}  ${entry.direction} ${entry.kind}  [code ${entry.statusCode}]",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = if (entry.direction == "IN") palette.primary else palette.onSurface,
                        )
                        if (entry.watchPackage.isNotBlank()) {
                            Text(
                                entry.watchPackage,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.onSurfaceVariant,
                            )
                        }
                        if (entry.payloadText.isNotBlank()) {
                            Text(
                                entry.payloadText,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalUltimatePalette.current
    Card(
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = palette.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.onSurface)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val palette = LocalUltimatePalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = palette.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SecretRow(
    label: String,
    value: String,
    revealed: Boolean,
    copyable: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
) {
    val palette = LocalUltimatePalette.current
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (!copyable || revealed) value else maskValue(value),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (copyable) {
                IconButton(onClick = onToggle) {
                    Icon(
                        if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (revealed) "Hide" else "Show",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onCopy) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.ult_huawei_copy),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun maskValue(raw: String): String {
    if (raw.length <= 10) return "••••••••"
    return "${raw.take(6)}…${raw.takeLast(4)}"
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    toast(context, context.getString(R.string.ult_huawei_copied))
}

private fun toast(context: Context, msg: String) {
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

private fun sendLocalCommand(
    context: Context,
    action: String,
    device: GBDevice,
    extras: Intent.() -> Unit = {},
) {
    val intent = Intent(action).apply {
        putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, device.address ?: "")
        extras()
    }
    LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
}
