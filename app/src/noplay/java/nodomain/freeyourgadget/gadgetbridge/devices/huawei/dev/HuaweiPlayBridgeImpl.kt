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

/** Offline stub for `mainline` and `banglejs` flavors (no INTERNET permission, no sockets). */
object HuaweiPlayBridgeImpl : HuaweiPlayBridgePlatform {
    override val isNetworkSupported: Boolean = false

    override fun fetchBytes(url: String, onProgress: ((Int) -> Unit)?): ByteArray =
        throw UnsupportedOperationException("HTTP downloads require the Play flavor")

    override fun startLocalServer(port: Int, token: String, delegate: HuaweiLocalBridgeDelegate): Boolean = false

    override fun stopLocalServer() = Unit

    override fun isLocalServerRunning(): Boolean = false

    override fun pushSseEvent(eventName: String, jsonData: String) = Unit
}
