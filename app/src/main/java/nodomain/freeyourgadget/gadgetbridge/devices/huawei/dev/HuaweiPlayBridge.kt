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

/**
 * Callback bridge invoked by the Play-flavor loopback HTTP/SSE server (`127.0.0.1`)
 * inside `DeviceCommunicationService`.
 */
interface HuaweiLocalBridgeDelegate {
    fun getStatusJson(): String
    fun getMessagesJson(sinceId: Long): String

    fun sendP2PMessage(
        watchPackage: String,
        watchFingerprint: String?,
        phonePackage: String?,
        phoneFingerprint: String?,
        payload: ByteArray,
        requestId: String?,
        callback: (ok: Boolean, statusCode: Int, message: String) -> Unit,
    )

    fun pingP2PApp(
        watchPackage: String,
        phonePackage: String?,
        requestId: String?,
        callback: (ok: Boolean, statusCode: Int, message: String) -> Unit,
    )

    fun sendP2PFile(
        watchPackage: String,
        watchFingerprint: String?,
        phonePackage: String?,
        phoneFingerprint: String?,
        fileName: String,
        data: ByteArray,
        requestId: String?,
        callback: (ok: Boolean, statusCode: Int, message: String) -> Unit,
    )

    fun installBinApp(
        data: ByteArray,
        method: String,
        callback: (ok: Boolean, statusCode: Int, message: String) -> Unit,
    )
}

/**
 * Seam between the network-free `mainline`/`banglejs` flavors and the `play` flavor.
 * Both `src/noplay` and `src/play` supply `object HuaweiPlayBridgeImpl : HuaweiPlayBridgePlatform`.
 */
interface HuaweiPlayBridgePlatform {
    val isNetworkSupported: Boolean

    @Throws(Exception::class)
    fun fetchBytes(url: String, onProgress: ((Int) -> Unit)?): ByteArray

    fun startLocalServer(port: Int, token: String, delegate: HuaweiLocalBridgeDelegate): Boolean

    fun stopLocalServer()

    fun isLocalServerRunning(): Boolean

    fun pushSseEvent(eventName: String, jsonData: String)
}

object HuaweiPlayBridge {
    @JvmStatic
    val isNetworkSupported: Boolean
        get() = HuaweiPlayBridgeImpl.isNetworkSupported

    @JvmStatic
    @Throws(Exception::class)
    fun fetchBytes(url: String, onProgress: ((Int) -> Unit)? = null): ByteArray =
        HuaweiPlayBridgeImpl.fetchBytes(url, onProgress)

    @JvmStatic
    fun startLocalServer(port: Int, token: String, delegate: HuaweiLocalBridgeDelegate): Boolean =
        HuaweiPlayBridgeImpl.startLocalServer(port, token, delegate)

    @JvmStatic
    fun stopLocalServer() = HuaweiPlayBridgeImpl.stopLocalServer()

    @JvmStatic
    fun isLocalServerRunning(): Boolean = HuaweiPlayBridgeImpl.isLocalServerRunning()

    @JvmStatic
    fun pushSseEvent(eventName: String, jsonData: String) =
        HuaweiPlayBridgeImpl.pushSseEvent(eventName, jsonData)
}
