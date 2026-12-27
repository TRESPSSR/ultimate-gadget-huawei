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
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Interop helper for launching AlpineQuest Pro/Lite directly with a waypoint coordinate
 * or GPX track exported from the Huawei watch.
 */
object AlpineQuestLauncher {
    private const val PKG_FULL = "psyberia.alpinequest.full"
    private const val PKG_FREE = "psyberia.alpinequest.free"
    private const val ACTION_DISPLAY_LOCATION = "net.psyberia.intent.action.DISPLAY_LOCATION"

    fun findInstalledPackage(ctx: Context): String? {
        val pm = ctx.packageManager
        for (pkg in listOf(PKG_FULL, PKG_FREE)) {
            val found = runCatching {
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            }.isSuccess
            if (found) return pkg
        }
        return null
    }

    fun openLocation(ctx: Context, lat: Double, lon: Double, name: String) {
        val pkg = findInstalledPackage(ctx)
        if (pkg != null) {
            val direct = Intent(ACTION_DISPLAY_LOCATION).apply {
                setPackage(pkg)
                putExtra("lat", lat)
                putExtra("lon", lon)
                putExtra("latitude", lat)
                putExtra("longitude", lon)
                putExtra("name", name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { ctx.startActivity(direct) }.isSuccess) {
                return
            }
        }
        val geo = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})"),
        ).apply {
            if (pkg != null) setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { ctx.startActivity(geo) }.isFailure) {
            val chooser = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(chooser) }.isFailure) {
                Toast.makeText(ctx, "No map app found for location", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openGpxFile(ctx: Context, gpxFile: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.screenshot_provider", gpxFile)
        val pkg = findInstalledPackage(ctx)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/gpx+xml")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (pkg != null) setPackage(pkg)
        }
        if (runCatching { ctx.startActivity(intent) }.isFailure) {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(Intent.createChooser(fallback, gpxFile.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
