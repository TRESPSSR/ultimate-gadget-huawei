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
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Self-hosted JSON catalog (`index.json`) loader and SHA-256 verifier for Huawei Lite Wearable
 * `.bin` apps. Supports `file://` and `content://` in all flavors, and `http(s)://` on `play`.
 */
object HuaweiStoreCatalog {
    data class HuaweiStoreApp(
        val packageName: String,
        val name: String,
        val versionName: String,
        val versionCode: Int,
        val size: Long,
        val sha256: String,
        val description: String,
        val downloadUrl: String,
    )

    @JvmStatic
    fun resolveUrl(baseUrl: String, relative: String): String {
        val relTrimmed = relative.trim()
        if (relTrimmed.startsWith("http://", ignoreCase = true) ||
            relTrimmed.startsWith("https://", ignoreCase = true) ||
            relTrimmed.startsWith("file://", ignoreCase = true) ||
            relTrimmed.startsWith("content://", ignoreCase = true)
        ) {
            return relTrimmed
        }
        return try {
            val resolved = URI.create(baseUrl.trim()).resolve(relTrimmed).toString()
            if (resolved.startsWith("file:/") && !resolved.startsWith("file:///")) {
                "file:///" + resolved.removePrefix("file:/")
            } else {
                resolved
            }
        } catch (_: Exception) {
            relTrimmed
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun parseCatalogJson(jsonText: String, baseUrl: String): List<HuaweiStoreApp> {
        return try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("apps") ?: return emptyList()
            val out = ArrayList<HuaweiStoreApp>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("package", "").trim()
                val dl = obj.optString("download", "").trim()
                if (pkg.isEmpty() || dl.isEmpty()) continue
                out.add(
                    HuaweiStoreApp(
                        packageName = pkg,
                        name = obj.optString("name", pkg).ifBlank { pkg },
                        versionName = obj.optString("versionName", "").trim(),
                        versionCode = obj.optInt("versionCode", 0),
                        size = obj.optLong("size", -1L),
                        sha256 = obj.optString("sha256", "").trim().lowercase(Locale.ROOT),
                        description = obj.optString("description", "").trim(),
                        downloadUrl = resolveUrl(baseUrl, dl),
                    ),
                )
            }
            out
        } catch (e: Exception) {
            throw IOException("Invalid catalog JSON: ${e.message}", e)
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun fetchCatalog(context: Context, catalogUrl: String): List<HuaweiStoreApp> {
        val bytes = readUrlBytes(context, catalogUrl.trim(), null)
        return parseCatalogJson(String(bytes, StandardCharsets.UTF_8), catalogUrl.trim())
    }

    @JvmStatic
    @Throws(Exception::class)
    fun downloadApp(
        context: Context,
        app: HuaweiStoreApp,
        onProgress: ((Int) -> Unit)? = null,
    ): File {
        val bytes = readUrlBytes(context, app.downloadUrl, onProgress)
        if (app.sha256.isNotEmpty()) {
            val actual = sha256Hex(bytes)
            if (!actual.equals(app.sha256, ignoreCase = true)) {
                throw IOException("SHA-256 mismatch: expected ${app.sha256}, got $actual")
            }
        }
        val dir = File(context.cacheDir, "huawei_store").apply { mkdirs() }
        val safePkg = app.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dest = File(dir, "$safePkg.bin")
        dest.writeBytes(bytes)
        return dest
    }

    @JvmStatic
    fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun readUrlBytes(context: Context, url: String, onProgress: ((Int) -> Unit)?): ByteArray {
        return when {
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                if (!HuaweiPlayBridge.isNetworkSupported) {
                    throw UnsupportedOperationException(
                        "HTTP/HTTPS store catalogs require the Play flavor. Use a file:// or content:// URI on Mainline."
                    )
                }
                HuaweiPlayBridge.fetchBytes(url, onProgress)
            }
            url.startsWith("content://", ignoreCase = true) || url.startsWith("file://", ignoreCase = true) -> {
                val uri = Uri.parse(url)
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Cannot open $url")
                input.use { stream ->
                    val data = stream.readBytes()
                    onProgress?.invoke(100)
                    data
                }
            }
            else -> {
                val f = File(url)
                if (!f.exists()) throw IOException("File not found: $url")
                val data = f.readBytes()
                onProgress?.invoke(100)
                data
            }
        }
    }
}
