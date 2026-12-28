/*  Copyright (C) 2025-2026 Me7c7, UltimateGadget contributors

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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p;

import android.net.Uri;
import android.widget.Toast;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiBinAppParser;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiCustomAppRegistry;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiPlayBridge;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.packets.P2P;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiAppManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiP2PManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiUploadManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.SendFileUploadInfo;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.UriHelper;

/**
 * DevEco Assistant P2P installer service (`com.huawei.deveco.assistant` <-> `in.huawei.bundlems`).
 * Uploads a signed Lite Wearable `.bin` as `entry.bin` over file upload type 7, then issues the
 * P2P install trigger command so newer HarmonyOS watches accept developer builds directly.
 */
public class HuaweiP2PDevAssistApp extends HuaweiBaseP2PService {
    private static final Logger LOG = LoggerFactory.getLogger(HuaweiP2PDevAssistApp.class);
    private final AtomicBoolean isRegistered = new AtomicBoolean(false);
    private volatile String lastPackageHint = "";

    public static final String MODULE = "com.huawei.deveco.assistant";
    public static final String WATCH_PACKAGE = "in.huawei.bundlems";
    public static final String WATCH_FINGERPRINT = "SystemApp";
    public static final String LOCAL_FINGERPRINT = "6FBE60CD9B58DC150C8FFE89C7D579CA2F33D6A7C30C5619655DE2C0B9C02C63";

    public HuaweiP2PDevAssistApp(HuaweiP2PManager manager) {
        super(manager);
    }

    public static HuaweiP2PDevAssistApp getRegisteredInstance(HuaweiP2PManager manager) {
        return (HuaweiP2PDevAssistApp) manager.getRegisteredService(MODULE);
    }

    @Override
    public String getModule() {
        return MODULE;
    }

    @Override
    public String getPackage() {
        return WATCH_PACKAGE;
    }

    @Override
    public String getFingerprint() {
        return WATCH_FINGERPRINT;
    }

    @Override
    public String getLocalFingerprint() {
        return LOCAL_FINGERPRINT;
    }

    @Override
    public String getPingPackage() {
        return MODULE;
    }

    @Override
    public void registered() {
        isRegistered.set(true);
    }

    @Override
    public void unregister() {
        isRegistered.set(false);
    }

    public boolean isRegistered() {
        return isRegistered.get();
    }

    @Override
    protected int onPingPacket(P2P.P2PCommand.Response packet) {
        return 0xcd;
    }

    @Override
    public void handleData(byte[] data) {
        String deviceAddress = manager.getSupportProvider().getDevice() != null
                ? manager.getSupportProvider().getDevice().getAddress() : "";
        if (data == null || data.length < 1) {
            LOG.warn("HuaweiP2PDevAssistApp received empty payload");
            return;
        }
        int event = data[0] & 0xFF;
        int retCode = data.length >= 2 ? (data[1] & 0xFF) : 0;
        LOG.info("HuaweiP2PDevAssistApp event=0x{} retCode={}", Integer.toHexString(event), retCode);
        switch (event) {
            case 0x65:
                emit(deviceAddress, lastPackageHint, retCode, 10, "STARTED", "DevEco Assistant install started");
                break;
            case 0x66:
                HuaweiCustomAppRegistry.consumePendingInstallForPackage(manager.getSupportProvider().getContext(), lastPackageHint);
                GB.toast(manager.getSupportProvider().getContext(), "DevEco app installed successfully", Toast.LENGTH_SHORT, GB.INFO);
                emit(deviceAddress, lastPackageHint, retCode, 100, "INSTALLED", "DevEco app installed successfully");
                manager.getSupportProvider().getHuaweiAppManager().requestAppList();
                break;
            case 0x67: {
                String hint = describeDevEcoError(retCode);
                String msg = "DevEco install failed (error " + retCode + ")" + (hint.isEmpty() ? "" : " — " + hint);
                GB.toast(manager.getSupportProvider().getContext(), msg, Toast.LENGTH_LONG, GB.ERROR);
                emit(deviceAddress, lastPackageHint, retCode, 0, "FAILED", msg);
                HuaweiCustomAppRegistry.clearPendingInstall();
                break;
            }
            case 0x68:
                emit(deviceAddress, lastPackageHint, retCode, 10, "UNINSTALL_STARTED", "DevEco uninstall started");
                break;
            case 0x69:
                GB.toast(manager.getSupportProvider().getContext(), "DevEco app uninstalled successfully", Toast.LENGTH_SHORT, GB.INFO);
                emit(deviceAddress, lastPackageHint, retCode, 100, "UNINSTALLED", "DevEco app uninstalled");
                manager.getSupportProvider().getHuaweiAppManager().requestAppList();
                break;
            case 0x6A: {
                String msg = "DevEco uninstall failed (error " + retCode + ")";
                GB.toast(manager.getSupportProvider().getContext(), msg, Toast.LENGTH_LONG, GB.ERROR);
                emit(deviceAddress, lastPackageHint, retCode, 0, "UNINSTALL_FAILED", msg);
                break;
            }
            default:
                emit(deviceAddress, lastPackageHint, retCode, -1, "EVENT", "DevEco event 0x" + Integer.toHexString(event) + " code=" + retCode);
                break;
        }
    }

    public static String describeDevEcoError(int code) {
        switch (code) {
            case 23:
                return "signature verification failed";
            case 27:
                return "incompatible or missing permission";
            case 28:
                return "version downgrade (bump config.json version.code)";
            case 40:
                return "invalid package/config parse error";
            case 46:
                return "invalid reqPermissions (requires usedScene: { ability, when })";
            case 47:
                return "invalid profile or ability declaration";
            case 103:
                return HuaweiAppManager.buildInstallFailureHint(-1);
            default:
                return "";
        }
    }

    private void emit(String deviceAddress, String pkg, int code, int progress, String phase, String message) {
        HuaweiDevEvents.emitDevAssistStatus(manager.getSupportProvider().getContext(), deviceAddress, pkg, code, progress, phase, message);
        HuaweiCustomAppRegistry.recordLog(manager.getSupportProvider().getContext(), deviceAddress, "IN", "INSTALL", pkg, MODULE, code, message, 0);
        try {
            JSONObject obj = new JSONObject();
            obj.put("deviceAddress", deviceAddress == null ? "" : deviceAddress);
            obj.put("packageName", pkg == null ? "" : pkg);
            obj.put("statusCode", code);
            obj.put("progress", progress);
            obj.put("phase", phase);
            obj.put("message", message);
            HuaweiPlayBridge.pushSseEvent("install_status", obj.toString());
        } catch (Exception ignored) {
        }
    }

    public void uninstallDevApp(final String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return;
        }
        String pkg = packageName.trim();
        this.lastPackageHint = pkg;
        byte[] bytes = ("." + pkg).getBytes(StandardCharsets.UTF_8);
        bytes[0] = 1;
        String deviceAddress = manager.getSupportProvider().getDevice() != null
                ? manager.getSupportProvider().getDevice().getAddress() : "";
        emit(deviceAddress, pkg, 0, 0, "UNINSTALL_QUEUED", "Requesting DevEco uninstall of " + pkg);
        sendCommand(bytes, (code, data) -> LOG.info("HuaweiP2PDevAssistApp uninstall ACK code={}", code));
    }

    public void installDevApp(final Uri uri) {
        try {
            final UriHelper uriHelper = UriHelper.get(uri, manager.getSupportProvider().getContext());
            byte[] appData = readAll(uriHelper);
            installDevAppBytes(appData, null);
        } catch (IOException e) {
            LOG.error("HuaweiP2PDevAssistApp installDevApp error", e);
            String deviceAddress = manager.getSupportProvider().getDevice() != null
                    ? manager.getSupportProvider().getDevice().getAddress() : "";
            emit(deviceAddress, "", -1, 0, "ERROR", "Failed to read .bin: " + e.getMessage());
        }
    }

    public void installDevAppBytes(byte[] data, String packageNameHint) {
        if (data == null || data.length == 0) {
            return;
        }
        String resolvedPkg = packageNameHint != null ? packageNameHint.trim() : "";
        try {
            HuaweiBinAppParser parser = new HuaweiBinAppParser();
            parser.parseData(data);
            if (parser.getPackageName() != null && !parser.getPackageName().isEmpty()) {
                resolvedPkg = parser.getPackageName();
            }
            HuaweiCustomAppRegistry.setPendingInstallMetadata(
                    parser.getPackageName(),
                    parser.getWearEngineFingerprint(),
                    parser.getAppName(),
                    parser.getVersionName()
            );
        } catch (Exception e) {
            LOG.warn("Could not pre-parse .bin for DevEco metadata: {}", e.getMessage());
        }
        this.lastPackageHint = resolvedPkg;
        sendAppFile(data, resolvedPkg);
    }

    private void sendAppFile(byte[] data, final String pkg) {
        final String deviceAddress = manager.getSupportProvider().getDevice() != null
                ? manager.getSupportProvider().getDevice().getAddress() : "";
        HuaweiUploadManager.FileUploadInfo fileInfo = new HuaweiUploadManager.FileUploadInfo();
        fileInfo.setFileType((byte) 7);
        fileInfo.setFileName("entry.bin");
        fileInfo.setUploadData(new HuaweiUploadManager.UploadDataBuffer(data));
        fileInfo.setSrcPackage(this.getModule());
        fileInfo.setDstPackage(this.getPackage());
        fileInfo.setSrcFingerprint(this.getLocalFingerprint());
        fileInfo.setDstFingerprint(this.getFingerprint());

        final HuaweiUploadManager uploadManager = manager.getSupportProvider().getUploadManager();
        fileInfo.setFileUploadCallback(new HuaweiUploadManager.FileUploadCallback() {
            @Override
            public void onUploadStart() {
                uploadManager.setDeviceBusy();
                emit(deviceAddress, pkg, 0, 0, "UPLOADING", "Uploading entry.bin via DevEco P2P...");
            }

            @Override
            public void onUploadProgress(int progress) {
                manager.getSupportProvider().onUploadProgress(R.string.updatefirmwareoperation_update_in_progress, progress, true);
                emit(deviceAddress, pkg, 0, progress, "UPLOADING", "Uploading entry.bin: " + progress + "%");
            }

            @Override
            public void onUploadComplete() {
                uploadManager.unsetDeviceBusy();
                emit(deviceAddress, pkg, 0, 100, "TRIGGERING", "Upload complete, triggering install...");
                byte[] bytes = ".entry.bin".getBytes(StandardCharsets.UTF_8);
                bytes[0] = 0;
                sendCommand(bytes, (code, respData) -> {
                    LOG.info("HuaweiP2PDevAssistApp trigger ACK code={}", code);
                    emit(deviceAddress, pkg, code, 100, "TRIGGERED", "Install command sent (ACK 0x" + Integer.toHexString(code) + ")");
                });
            }

            @Override
            public void onError(int code) {
                uploadManager.unsetDeviceBusy();
                String msg = "DevEco upload error: " + code;
                emit(deviceAddress, pkg, code, 0, "UPLOAD_ERROR", msg);
                GB.toast(manager.getSupportProvider().getContext(), msg, Toast.LENGTH_LONG, GB.ERROR);
            }
        });

        uploadManager.setFileUploadInfo(fileInfo);
        try {
            SendFileUploadInfo sendFileUploadInfo = new SendFileUploadInfo(manager.getSupportProvider(), uploadManager);
            sendFileUploadInfo.doPerform();
        } catch (IOException e) {
            uploadManager.unsetDeviceBusy();
            LOG.error("Failed to send DevEco file upload info", e);
            emit(deviceAddress, pkg, -1, 0, "ERROR", "Failed to start upload: " + e.getMessage());
        }
    }

    private static byte[] readAll(UriHelper uriHelper) throws IOException {
        try (InputStream in = uriHelper.openInputStream();
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
            }
            return buffer.toByteArray();
        }
    }
}
