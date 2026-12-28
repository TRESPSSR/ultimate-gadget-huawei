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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiCustomAppRegistry;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.HuaweiTactixRouter;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiPlayBridge;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.packets.P2P;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiP2PManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiUploadManager;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.SendFileUploadInfo;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.SendP2PCommand;

/**
 * Universal Wear Engine (service 0x34) P2P bridge for arbitrary custom Huawei Lite Wearable apps.
 * Handles bidirectional messages (cmdId 1/2/3), incoming/outgoing P2P file transfers (type 7),
 * auto-discovery, serialized sends with ACK timeouts, opt-in external broadcast intents, and
 * Play-flavor localhost SSE event pushes.
 */
public class HuaweiP2PCustomAppBridge {
    private static final Logger LOG = LoggerFactory.getLogger(HuaweiP2PCustomAppBridge.class);

    public static final int ACK_PING_OK = 0xCD;
    public static final int ACK_APP_CLOSED_OR_MISMATCH = 0xCE;
    public static final int ACK_DATA_OK = 0xCF;
    public static final int ACK_WAKE_OK = 0xD1;

    private static final long SEND_TIMEOUT_MS = 15_000L;
    private static final long PING_TIMEOUT_MS = 10_000L;
    private static final int MAX_LOG_PREVIEW_BYTES = 1024;
    private static final String RECEIVED_FILES_DIR = "huawei_p2p_files";

    public interface ResultCallback {
        void onResult(boolean ok, int statusCode, String message);
    }

    private static final class PendingRequest {
        final String watchPackage;
        final String phonePackage;
        final String kind;
        final String requestId;
        final ResultCallback callback;
        final ScheduledFuture<?> timeoutFuture;

        PendingRequest(
                String watchPackage,
                String phonePackage,
                String kind,
                @Nullable String requestId,
                @Nullable ResultCallback callback,
                ScheduledFuture<?> timeoutFuture
        ) {
            this.watchPackage = watchPackage;
            this.phonePackage = phonePackage;
            this.kind = kind;
            this.requestId = requestId;
            this.callback = callback;
            this.timeoutFuture = timeoutFuture;
        }
    }

    private final HuaweiP2PManager manager;
    private final ConcurrentHashMap<Short, PendingRequest> pendingRequests = new ConcurrentHashMap<>();

    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "HuaweiCustomP2P-Send");
        t.setDaemon(true);
        return t;
    });

    private final ScheduledExecutorService timeoutExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "HuaweiCustomP2P-Timeout");
        t.setDaemon(true);
        return t;
    });

    public HuaweiP2PCustomAppBridge(HuaweiP2PManager manager) {
        this.manager = manager;
    }

    public void shutdown() {
        for (Short seq : pendingRequests.keySet()) {
            PendingRequest pending = pendingRequests.remove(seq);
            if (pending != null) {
                pending.timeoutFuture.cancel(false);
                if (pending.callback != null) {
                    pending.callback.onResult(false, -1, "P2P bridge shut down");
                }
            }
        }
        sendExecutor.shutdownNow();
        timeoutExecutor.shutdownNow();
    }

    public void handleIncomingPacket(P2P.P2PCommand.Response packet) {
        if (packet == null) {
            return;
        }
        HuaweiSupportProvider sp = manager.getSupportProvider();
        Context ctx = sp.getContext();
        String deviceAddress = getDeviceAddress(sp);
        String srcPkg = safe(packet.srcPackage);
        String dstPkg = safe(packet.dstPackage);
        String srcFp = safe(packet.srcFingerprint);
        String dstFp = safe(packet.dstFingerprint);

        switch (packet.cmdId) {
            case 1: { // PING from watch app
                if (ctx != null) {
                    HuaweiCustomAppRegistry.recordDiscoveredApp(ctx, srcPkg, srcFp, dstPkg, dstFp);
                    if (HuaweiCustomAppRegistry.shouldAutoAck(ctx, srcPkg)) {
                        manager.sendAck(packet.sequenceId, dstPkg, srcPkg, ACK_PING_OK);
                    }
                }
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "IN", "PING", srcPkg, dstPkg, ACK_PING_OK, "Ping from watch", 0);
                pushSse("p2p_ping", buildPacketJson(deviceAddress, srcPkg, srcFp, dstPkg, dstFp, packet.sequenceId, ACK_PING_OK, "", 0, ""));
                break;
            }
            case 2: { // DATA from watch app
                byte[] data = packet.respData != null ? packet.respData : new byte[0];
                String preview = decodePayloadPreview(data);
                if (ctx != null) {
                    HuaweiCustomAppRegistry.recordDiscoveredApp(ctx, srcPkg, srcFp, dstPkg, dstFp);
                    if (HuaweiCustomAppRegistry.shouldAutoAck(ctx, srcPkg)) {
                        manager.sendAck(packet.sequenceId, dstPkg, srcPkg, ACK_DATA_OK);
                    }
                    if (HuaweiCustomAppRegistry.isIntentApiEnabled(ctx)) {
                        Intent out = new Intent(HuaweiDevEvents.ACTION_EXT_P2P_MESSAGE);
                        out.putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, deviceAddress);
                        out.putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, srcPkg);
                        out.putExtra(HuaweiDevEvents.EXTRA_WATCH_FINGERPRINT, srcFp);
                        out.putExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE, dstPkg);
                        out.putExtra(HuaweiDevEvents.EXTRA_PHONE_FINGERPRINT, dstFp);
                        out.putExtra(HuaweiDevEvents.EXTRA_SEQUENCE_ID, (int) packet.sequenceId);
                        out.putExtra(HuaweiDevEvents.EXTRA_DATA, new String(data, StandardCharsets.UTF_8));
                        out.putExtra(HuaweiDevEvents.EXTRA_DATA_BYTES, data);
                        ctx.sendBroadcast(out);
                    }
                }
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "IN", "DATA", srcPkg, dstPkg, ACK_DATA_OK, preview, data.length);
                pushSse("p2p_message", buildPacketJson(deviceAddress, srcPkg, srcFp, dstPkg, dstFp, packet.sequenceId, ACK_DATA_OK, preview, data.length, ""));
                HuaweiTactixRouter.onIncomingWatchMessage(ctx, sp, srcPkg, srcFp, data);
                break;
            }
            case 3: { // ACK from watch app for our outgoing PING or DATA
                int code = packet.respCode & 0xFF;
                boolean ok = isSuccessAck(code);
                String msg = describeAckCode(code);
                PendingRequest pending = pendingRequests.remove(packet.sequenceId);
                String reqId = "";
                if (pending != null) {
                    pending.timeoutFuture.cancel(false);
                    reqId = safe(pending.requestId);
                    if (pending.callback != null) {
                        pending.callback.onResult(ok, code, msg);
                    }
                }
                if (ctx != null && HuaweiCustomAppRegistry.isIntentApiEnabled(ctx)) {
                    Intent out = new Intent(HuaweiDevEvents.ACTION_EXT_P2P_ACK);
                    out.putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, deviceAddress);
                    out.putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, srcPkg);
                    out.putExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE, dstPkg);
                    out.putExtra(HuaweiDevEvents.EXTRA_SEQUENCE_ID, (int) packet.sequenceId);
                    out.putExtra(HuaweiDevEvents.EXTRA_STATUS_CODE, code);
                    out.putExtra(HuaweiDevEvents.EXTRA_SUCCESS, ok);
                    out.putExtra(HuaweiDevEvents.EXTRA_REQUEST_ID, reqId);
                    out.putExtra(HuaweiDevEvents.EXTRA_MESSAGE, msg);
                    ctx.sendBroadcast(out);
                }
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "IN", "ACK", srcPkg, dstPkg, code, msg, 0);
                pushSse("p2p_ack", buildPacketJson(deviceAddress, srcPkg, srcFp, dstPkg, dstFp, packet.sequenceId, code, msg, 0, reqId));
                break;
            }
            default:
                LOG.debug("HuaweiP2PCustomAppBridge ignoring cmdId={} from {}", packet.cmdId, srcPkg);
                break;
        }
    }

    public void handleIncomingFile(
            String srcPackage,
            String dstPackage,
            String srcFingerprint,
            String dstFingerprint,
            String filename,
            byte[] data
    ) {
        HuaweiSupportProvider sp = manager.getSupportProvider();
        Context ctx = sp.getContext();
        String deviceAddress = getDeviceAddress(sp);
        String srcPkg = safe(srcPackage);
        String dstPkg = safe(dstPackage);
        String srcFp = safe(srcFingerprint);
        String safeName = sanitizeFileName(filename);
        byte[] bytes = data != null ? data : new byte[0];

        String savedPath = "";
        if (ctx != null) {
            HuaweiCustomAppRegistry.recordDiscoveredApp(ctx, srcPkg, srcFp, dstPkg, safe(dstFingerprint));
            File dir = new File(ctx.getCacheDir(), RECEIVED_FILES_DIR);
            if (dir.exists() || dir.mkdirs()) {
                File outFile = new File(dir, System.currentTimeMillis() + "_" + safeName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(bytes);
                    savedPath = outFile.getAbsolutePath();
                } catch (IOException e) {
                    LOG.error("Failed to save incoming P2P file {}", safeName, e);
                }
            }
            if (HuaweiCustomAppRegistry.isIntentApiEnabled(ctx)) {
                Intent out = new Intent(HuaweiDevEvents.ACTION_EXT_P2P_FILE);
                out.putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, deviceAddress);
                out.putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, srcPkg);
                out.putExtra(HuaweiDevEvents.EXTRA_WATCH_FINGERPRINT, srcFp);
                out.putExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE, dstPkg);
                out.putExtra(HuaweiDevEvents.EXTRA_PHONE_FINGERPRINT, safe(dstFingerprint));
                out.putExtra(HuaweiDevEvents.EXTRA_FILE_NAME, safeName);
                out.putExtra(HuaweiDevEvents.EXTRA_FILE_PATH, savedPath);
                out.putExtra(HuaweiDevEvents.EXTRA_FILE_SIZE, bytes.length);
                ctx.sendBroadcast(out);
            }
        }

        String summary = safeName + " (" + bytes.length + " bytes)" + (savedPath.isEmpty() ? "" : " -> " + savedPath);
        HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "IN", "FILE", srcPkg, dstPkg, 0, summary, bytes.length);
        HuaweiTactixRouter.onIncomingWatchFile(ctx, sp, srcPkg, srcFp, safeName, savedPath, bytes);
        try {
            JSONObject obj = new JSONObject();
            obj.put("deviceAddress", deviceAddress);
            obj.put("watchPackage", srcPkg);
            obj.put("watchFingerprint", srcFp);
            obj.put("phonePackage", dstPkg);
            obj.put("fileName", safeName);
            obj.put("filePath", savedPath);
            obj.put("fileSize", bytes.length);
            pushSse("p2p_file", obj.toString());
        } catch (Exception ignored) {
        }
    }

    public void sendMessage(
            String watchPackage,
            @Nullable String watchFingerprint,
            @Nullable String phonePackage,
            @Nullable String phoneFingerprint,
            byte[] payload,
            @Nullable String requestId,
            @Nullable ResultCallback callback
    ) {
        HuaweiSupportProvider sp = manager.getSupportProvider();
        Context ctx = sp.getContext();
        String targetPkg = safe(watchPackage).trim();
        if (targetPkg.isEmpty()) {
            notifyError(callback, -1, "Watch package name is required");
            return;
        }
        byte[] bytes = payload != null ? payload : new byte[0];
        String resolvedPhonePkg = ctx != null
                ? HuaweiCustomAppRegistry.resolvePhonePackage(ctx, targetPkg, phonePackage)
                : safe(phonePackage);
        String resolvedPhoneFp = ctx != null
                ? HuaweiCustomAppRegistry.resolvePhoneFingerprint(ctx, targetPkg, phoneFingerprint)
                : safe(phoneFingerprint);
        String resolvedWatchFp = ctx != null
                ? HuaweiCustomAppRegistry.resolveWatchFingerprint(ctx, targetPkg, watchFingerprint)
                : safe(watchFingerprint);
        String deviceAddress = getDeviceAddress(sp);

        sendExecutor.execute(() -> {
            short seq = manager.getNextSequence();
            ScheduledFuture<?> timeout = scheduleTimeout(seq, SEND_TIMEOUT_MS, deviceAddress, targetPkg, resolvedPhonePkg, "DATA");
            pendingRequests.put(seq, new PendingRequest(targetPkg, resolvedPhonePkg, "DATA", requestId, callback, timeout));
            try {
                SendP2PCommand cmd = new SendP2PCommand(
                        sp,
                        (byte) 2,
                        seq,
                        resolvedPhonePkg,
                        targetPkg,
                        resolvedPhoneFp,
                        resolvedWatchFp,
                        bytes,
                        0
                );
                cmd.doPerform();
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "DATA", targetPkg, resolvedPhonePkg, 0, decodePayloadPreview(bytes), bytes.length);
            } catch (Exception e) {
                PendingRequest removed = pendingRequests.remove(seq);
                if (removed != null) {
                    removed.timeoutFuture.cancel(false);
                }
                LOG.error("Failed to send P2P message to {}", targetPkg, e);
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "DATA", targetPkg, resolvedPhonePkg, -1, "Send failed: " + e.getMessage(), bytes.length);
                notifyError(callback, -1, "Send failed: " + e.getMessage());
            }
        });
    }

    public void pingApp(
            String watchPackage,
            @Nullable String phonePackage,
            @Nullable String requestId,
            @Nullable ResultCallback callback
    ) {
        HuaweiSupportProvider sp = manager.getSupportProvider();
        Context ctx = sp.getContext();
        String targetPkg = safe(watchPackage).trim();
        if (targetPkg.isEmpty()) {
            notifyError(callback, -1, "Watch package name is required");
            return;
        }
        String resolvedPhonePkg = ctx != null
                ? HuaweiCustomAppRegistry.resolvePhonePackage(ctx, targetPkg, phonePackage)
                : safe(phonePackage);
        String deviceAddress = getDeviceAddress(sp);

        sendExecutor.execute(() -> {
            short seq = manager.getNextSequence();
            ScheduledFuture<?> timeout = scheduleTimeout(seq, PING_TIMEOUT_MS, deviceAddress, targetPkg, resolvedPhonePkg, "PING");
            pendingRequests.put(seq, new PendingRequest(targetPkg, resolvedPhonePkg, "PING", requestId, callback, timeout));
            try {
                SendP2PCommand cmd = new SendP2PCommand(
                        sp,
                        (byte) 1,
                        seq,
                        resolvedPhonePkg,
                        targetPkg,
                        null,
                        null,
                        null,
                        0
                );
                cmd.doPerform();
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "PING", targetPkg, resolvedPhonePkg, 0, "Ping watch app", 0);
            } catch (Exception e) {
                PendingRequest removed = pendingRequests.remove(seq);
                if (removed != null) {
                    removed.timeoutFuture.cancel(false);
                }
                LOG.error("Failed to ping P2P app {}", targetPkg, e);
                HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "PING", targetPkg, resolvedPhonePkg, -1, "Ping failed: " + e.getMessage(), 0);
                notifyError(callback, -1, "Ping failed: " + e.getMessage());
            }
        });
    }

    public void sendFile(
            String watchPackage,
            @Nullable String watchFingerprint,
            @Nullable String phonePackage,
            @Nullable String phoneFingerprint,
            String fileName,
            byte[] data,
            @Nullable String requestId,
            @Nullable ResultCallback callback
    ) {
        HuaweiSupportProvider sp = manager.getSupportProvider();
        Context ctx = sp.getContext();
        String targetPkg = safe(watchPackage).trim();
        if (targetPkg.isEmpty()) {
            notifyError(callback, -1, "Watch package name is required");
            return;
        }
        if (data == null || data.length == 0) {
            notifyError(callback, -1, "File data is empty");
            return;
        }
        String safeName = sanitizeFileName(fileName);
        String resolvedPhonePkg = ctx != null
                ? HuaweiCustomAppRegistry.resolvePhonePackage(ctx, targetPkg, phonePackage)
                : safe(phonePackage);
        String resolvedPhoneFp = ctx != null
                ? HuaweiCustomAppRegistry.resolvePhoneFingerprint(ctx, targetPkg, phoneFingerprint)
                : safe(phoneFingerprint);
        String resolvedWatchFp = ctx != null
                ? HuaweiCustomAppRegistry.resolveWatchFingerprint(ctx, targetPkg, watchFingerprint)
                : safe(watchFingerprint);
        String deviceAddress = getDeviceAddress(sp);

        sendExecutor.execute(() -> {
            HuaweiUploadManager uploadManager = sp.getUploadManager();
            HuaweiUploadManager.FileUploadInfo fileInfo = new HuaweiUploadManager.FileUploadInfo();
            fileInfo.setFileType((byte) 7);
            fileInfo.setFileName(safeName);
            fileInfo.setUploadData(new HuaweiUploadManager.UploadDataBuffer(data));
            fileInfo.setSrcPackage(resolvedPhonePkg);
            fileInfo.setDstPackage(targetPkg);
            fileInfo.setSrcFingerprint(resolvedPhoneFp);
            fileInfo.setDstFingerprint(resolvedWatchFp);
            fileInfo.setFileUploadCallback(new HuaweiUploadManager.FileUploadCallback() {
                @Override
                public void onUploadStart() {
                    uploadManager.setDeviceBusy();
                    HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "FILE", targetPkg, resolvedPhonePkg, 0, "Uploading " + safeName, data.length);
                }

                @Override
                public void onUploadProgress(int progress) {
                    // Progress is tracked via upload manager.
                }

                @Override
                public void onUploadComplete() {
                    uploadManager.unsetDeviceBusy();
                    HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "FILE", targetPkg, resolvedPhonePkg, 0, "Sent file " + safeName, data.length);
                    notifyError(callback, 0, "File sent: " + safeName);
                }

                @Override
                public void onError(int code) {
                    uploadManager.unsetDeviceBusy();
                    String msg = "P2P file upload error " + code + " for " + safeName;
                    HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "OUT", "FILE", targetPkg, resolvedPhonePkg, code, msg, data.length);
                    notifyError(callback, code, msg);
                }
            });

            uploadManager.setFileUploadInfo(fileInfo);
            try {
                SendFileUploadInfo req = new SendFileUploadInfo(sp, uploadManager);
                req.doPerform();
            } catch (IOException e) {
                uploadManager.unsetDeviceBusy();
                LOG.error("Failed to start P2P file upload to {}", targetPkg, e);
                notifyError(callback, -1, "File upload failed: " + e.getMessage());
            }
        });
    }

    private ScheduledFuture<?> scheduleTimeout(
            short seq,
            long timeoutMs,
            String deviceAddress,
            String watchPkg,
            String phonePkg,
            String kind
    ) {
        return timeoutExecutor.schedule(() -> {
            PendingRequest pending = pendingRequests.remove(seq);
            if (pending == null) {
                return;
            }
            String msg = kind + " timed out waiting for watch ACK (seq " + seq + ")";
            Context ctx = manager.getSupportProvider().getContext();
            HuaweiCustomAppRegistry.recordLog(ctx, deviceAddress, "IN", "ACK", watchPkg, phonePkg, -2, msg, 0);
            if (ctx != null && HuaweiCustomAppRegistry.isIntentApiEnabled(ctx)) {
                Intent out = new Intent(HuaweiDevEvents.ACTION_EXT_P2P_ACK);
                out.putExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS, deviceAddress);
                out.putExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE, watchPkg);
                out.putExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE, phonePkg);
                out.putExtra(HuaweiDevEvents.EXTRA_SEQUENCE_ID, (int) seq);
                out.putExtra(HuaweiDevEvents.EXTRA_STATUS_CODE, -2);
                out.putExtra(HuaweiDevEvents.EXTRA_SUCCESS, false);
                out.putExtra(HuaweiDevEvents.EXTRA_REQUEST_ID, safe(pending.requestId));
                out.putExtra(HuaweiDevEvents.EXTRA_MESSAGE, msg);
                ctx.sendBroadcast(out);
            }
            if (pending.callback != null) {
                pending.callback.onResult(false, -2, msg);
            }
        }, timeoutMs, TimeUnit.MILLISECONDS);
    }

    public static boolean isSuccessAck(int code) {
        int c = code & 0xFF;
        return c == ACK_DATA_OK || c == ACK_PING_OK || c == ACK_WAKE_OK || c == 0;
    }

    public static String describeAckCode(int code) {
        int c = code & 0xFF;
        switch (c) {
            case ACK_PING_OK:
                return "Ping OK (0xCD)";
            case ACK_DATA_OK:
                return "Delivered (0xCF)";
            case ACK_WAKE_OK:
                return "Wake OK (0xD1)";
            case ACK_APP_CLOSED_OR_MISMATCH:
                return "Watch app closed or fingerprint/package mismatch (0xCE)";
            default:
                return "ACK 0x" + Integer.toHexString(c).toUpperCase();
        }
    }

    public static String sanitizeFileName(@Nullable String name) {
        if (name == null) {
            return "file.bin";
        }
        String base = name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        base = base.replace("..", "_").trim();
        if (base.isEmpty() || base.equals(".")) {
            return "file.bin";
        }
        return base.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String decodePayloadPreview(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        int len = Math.min(data.length, MAX_LOG_PREVIEW_BYTES);
        String text = new String(data, 0, len, StandardCharsets.UTF_8);
        return data.length > MAX_LOG_PREVIEW_BYTES ? text + "…" : text;
    }

    private static String buildPacketJson(
            String deviceAddress,
            String watchPkg,
            String watchFp,
            String phonePkg,
            String phoneFp,
            short seq,
            int statusCode,
            String dataText,
            int dataSize,
            String requestId
    ) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("deviceAddress", deviceAddress);
            obj.put("watchPackage", watchPkg);
            obj.put("watchFingerprint", watchFp);
            obj.put("phonePackage", phonePkg);
            obj.put("phoneFingerprint", phoneFp);
            obj.put("sequenceId", (int) seq);
            obj.put("statusCode", statusCode);
            obj.put("data", dataText);
            obj.put("dataSize", dataSize);
            obj.put("requestId", requestId);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static void pushSse(String event, String json) {
        try {
            HuaweiPlayBridge.pushSseEvent(event, json);
        } catch (Exception ignored) {
        }
    }

    private static void notifyError(@Nullable ResultCallback callback, int code, String message) {
        if (callback != null) {
            callback.onResult(code == 0, code, message);
        }
    }

    private static String getDeviceAddress(HuaweiSupportProvider sp) {
        return sp.getDevice() != null && sp.getDevice().getAddress() != null
                ? sp.getDevice().getAddress() : "";
    }

    private static String safe(@Nullable String s) {
        return s != null ? s : "";
    }
}
