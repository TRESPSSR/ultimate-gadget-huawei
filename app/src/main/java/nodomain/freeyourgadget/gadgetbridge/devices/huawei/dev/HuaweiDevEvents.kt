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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev

import android.content.Context
import android.content.Intent
import androidx.localbroadcastmanager.content.LocalBroadcastManager

/**
 * Shared broadcast actions and extras for Huawei GT 5 Pro custom app installation,
 * DevEco Assistant P2P installs, watchface overwrite, and universal Wear Engine (0x34) P2P bridge.
 *
 * Internal actions are sent/received exclusively via [LocalBroadcastManager].
 * External actions (`HUAWEI_P2P_*`) are opt-in and dynamically registered in
 * `DeviceCommunicationService` only when the user enables the Intent P2P API.
 */
object HuaweiDevEvents {
    const val PREFIX = "nodomain.freeyourgadget.gadgetbridge"

    // Internal LocalBroadcast events (service -> UI)
    const val ACTION_INSTALL_STATUS = "$PREFIX.huawei.dev.INSTALL_STATUS"
    const val ACTION_DEV_ASSIST_STATUS = "$PREFIX.huawei.dev.DEV_ASSIST_STATUS"
    const val ACTION_P2P_LOG_UPDATED = "$PREFIX.huawei.dev.P2P_LOG_UPDATED"
    const val ACTION_LOCAL_SERVER_STATUS = "$PREFIX.huawei.dev.LOCAL_SERVER_STATUS"

    // Internal LocalBroadcast commands (UI -> DeviceCommunicationService)
    const val CMD_DEV_ASSIST_INSTALL = "$PREFIX.huawei.dev.CMD_DEV_ASSIST_INSTALL"
    const val CMD_DEV_ASSIST_UNINSTALL = "$PREFIX.huawei.dev.CMD_DEV_ASSIST_UNINSTALL"
    const val CMD_STANDARD_APP_INSTALL = "$PREFIX.huawei.dev.CMD_STANDARD_APP_INSTALL"
    const val CMD_STANDARD_APP_UNINSTALL = "$PREFIX.huawei.dev.CMD_STANDARD_APP_UNINSTALL"
    const val CMD_WATCHFACE_OVERWRITE_INSTALL = "$PREFIX.huawei.dev.CMD_WATCHFACE_OVERWRITE_INSTALL"
    const val CMD_P2P_SEND = "$PREFIX.huawei.dev.CMD_P2P_SEND"
    const val CMD_P2P_PING = "$PREFIX.huawei.dev.CMD_P2P_PING"
    const val CMD_P2P_SEND_FILE = "$PREFIX.huawei.dev.CMD_P2P_SEND_FILE"
    const val CMD_LOCAL_SERVER_REFRESH = "$PREFIX.huawei.dev.CMD_LOCAL_SERVER_REFRESH"
    const val CMD_TACTIX_PUSH_TILE = "$PREFIX.huawei.dev.CMD_TACTIX_PUSH_TILE"
    const val CMD_TACTIX_PUSH_PACK = "$PREFIX.huawei.dev.CMD_TACTIX_PUSH_PACK"
    const val CMD_TACTIX_SYNC_WPS = "$PREFIX.huawei.dev.CMD_TACTIX_SYNC_WPS"
    const val CMD_TACTIX_APPLY_NVG = "$PREFIX.huawei.dev.CMD_TACTIX_APPLY_NVG"
    const val CMD_TACTIX_APPLY_STEALTH = "$PREFIX.huawei.dev.CMD_TACTIX_APPLY_STEALTH"
    const val CMD_TACTIX_PUSH_TIMER = "$PREFIX.huawei.dev.CMD_TACTIX_PUSH_TIMER"
    const val CMD_TACTIX_PUSH_CFG = "$PREFIX.huawei.dev.CMD_TACTIX_PUSH_CFG"
    const val CMD_TACTIX_KILL_SWITCH = "$PREFIX.huawei.dev.CMD_TACTIX_KILL_SWITCH"
    const val CMD_TACTIX_SYS_SET = "$PREFIX.huawei.dev.CMD_TACTIX_SYS_SET"
    const val CMD_TACTIX_PUSH_GPS_TIME = "$PREFIX.huawei.dev.CMD_TACTIX_PUSH_GPS_TIME"

    // Opt-in external Broadcast Intent API (watch apps <-> external Android apps / Termux / scripts)
    const val ACTION_EXT_P2P_SEND = "$PREFIX.HUAWEI_P2P_SEND"
    const val ACTION_EXT_P2P_PING = "$PREFIX.HUAWEI_P2P_PING"
    const val ACTION_EXT_P2P_SEND_FILE = "$PREFIX.HUAWEI_P2P_SEND_FILE"
    const val ACTION_EXT_P2P_MESSAGE = "$PREFIX.HUAWEI_P2P_MESSAGE"
    const val ACTION_EXT_P2P_ACK = "$PREFIX.HUAWEI_P2P_ACK"
    const val ACTION_EXT_P2P_FILE = "$PREFIX.HUAWEI_P2P_FILE"

    // Option extra passed to onInstallApp for HarmonyOS 6.0.0.32+ watchface overwrite ("Write over one")
    const val EXTRA_WATCHFACE_OVERWRITE_NAME = "huawei_watchface_overwrite_name"

    // Common extras
    const val EXTRA_DEVICE_ADDRESS = "device_address"
    const val EXTRA_PACKAGE_NAME = "package_name"
    const val EXTRA_WATCH_PACKAGE = "watch_package"
    const val EXTRA_WATCH_FINGERPRINT = "watch_fingerprint"
    const val EXTRA_PHONE_PACKAGE = "phone_package"
    const val EXTRA_PHONE_FINGERPRINT = "phone_fingerprint"
    const val EXTRA_DATA = "data"
    const val EXTRA_DATA_BYTES = "data_bytes"
    const val EXTRA_FILE_URI = "file_uri"
    const val EXTRA_FILE_NAME = "file_name"
    const val EXTRA_FILE_PATH = "file_path"
    const val EXTRA_FILE_SIZE = "file_size"
    const val EXTRA_REQUEST_ID = "request_id"
    const val EXTRA_STATUS_CODE = "status_code"
    const val EXTRA_PROGRESS = "progress"
    const val EXTRA_PHASE = "phase"
    const val EXTRA_MESSAGE = "message"
    const val EXTRA_SUCCESS = "success"
    const val EXTRA_SEQUENCE_ID = "sequence_id"
    const val EXTRA_TACTIX_LAT = "tactix_lat"
    const val EXTRA_TACTIX_LON = "tactix_lon"
    const val EXTRA_TACTIX_ZOOM = "tactix_zoom"
    const val EXTRA_TACTIX_NVG = "tactix_nvg"
    const val EXTRA_TACTIX_STEALTH = "tactix_stealth"
    const val EXTRA_TACTIX_DISCONNECT = "tactix_disconnect"
    const val EXTRA_TACTIX_BRIGHTNESS = "tactix_brightness"
    const val EXTRA_TACTIX_GPS_MODE = "tactix_gps_mode"
    const val EXTRA_TACTIX_TIMER_SEC = "tactix_timer_sec"
    const val EXTRA_TACTIX_TIMER_REPEAT = "tactix_timer_repeat"
    const val EXTRA_TACTIX_WIPE_WATCH = "tactix_wipe_watch"
    const val EXTRA_TACTIX_WIPE_PHONE = "tactix_wipe_phone"
    const val EXTRA_TACTIX_SYS_KEY = "tactix_sys_key"
    const val EXTRA_TACTIX_SYS_VALUE = "tactix_sys_value"

    @JvmStatic
    fun emitInstallStatus(
        context: Context?,
        deviceAddress: String?,
        packageName: String?,
        statusCode: Int,
        progress: Int,
        phase: String,
        message: String,
    ) {
        if (context == null) return
        val intent = Intent(ACTION_INSTALL_STATUS).apply {
            putExtra(EXTRA_DEVICE_ADDRESS, deviceAddress ?: "")
            putExtra(EXTRA_PACKAGE_NAME, packageName ?: "")
            putExtra(EXTRA_STATUS_CODE, statusCode)
            putExtra(EXTRA_PROGRESS, progress)
            putExtra(EXTRA_PHASE, phase)
            putExtra(EXTRA_MESSAGE, message)
        }
        LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
    }

    @JvmStatic
    fun emitDevAssistStatus(
        context: Context?,
        deviceAddress: String?,
        packageName: String?,
        statusCode: Int,
        progress: Int,
        phase: String,
        message: String,
    ) {
        if (context == null) return
        val intent = Intent(ACTION_DEV_ASSIST_STATUS).apply {
            putExtra(EXTRA_DEVICE_ADDRESS, deviceAddress ?: "")
            putExtra(EXTRA_PACKAGE_NAME, packageName ?: "")
            putExtra(EXTRA_STATUS_CODE, statusCode)
            putExtra(EXTRA_PROGRESS, progress)
            putExtra(EXTRA_PHASE, phase)
            putExtra(EXTRA_MESSAGE, message)
        }
        LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
    }

    @JvmStatic
    fun emitP2PLogUpdated(context: Context?, deviceAddress: String?) {
        if (context == null) return
        val intent = Intent(ACTION_P2P_LOG_UPDATED).apply {
            putExtra(EXTRA_DEVICE_ADDRESS, deviceAddress ?: "")
        }
        LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
    }

    @JvmStatic
    fun emitLocalServerStatus(context: Context?, running: Boolean, port: Int, message: String) {
        if (context == null) return
        val intent = Intent(ACTION_LOCAL_SERVER_STATUS).apply {
            putExtra(EXTRA_SUCCESS, running)
            putExtra(EXTRA_STATUS_CODE, port)
            putExtra(EXTRA_MESSAGE, message)
        }
        LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
    }
}
