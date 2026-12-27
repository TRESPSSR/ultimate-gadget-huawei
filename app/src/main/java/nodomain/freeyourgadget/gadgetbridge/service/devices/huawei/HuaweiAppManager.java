/*  Copyright (C) 2024 Me7c7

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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei;

import android.widget.Toast;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiCustomAppRegistry;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiPlayBridge;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.packets.App;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDeviceApp;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.GetAppNames;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.requests.SendAppDelete;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

public class HuaweiAppManager {

    static Logger LOG = LoggerFactory.getLogger(HuaweiAppManager.class);

    public static class AppConfig {

        public String bundleName;
        public String vendor;
        public String version;


        public AppConfig(String jsonStr) {

            try {
                JSONObject config = new JSONObject(jsonStr);
                this.bundleName = config.getJSONObject("app").getString("bundleName");
                this.vendor = config.getJSONObject("app").getString("vendor");
                this.version = config.getJSONObject("app").getJSONObject("version").getString("name");

            } catch (Exception e) {
                LOG.error("Error decode app config", e);
            }
        }

    }

    private final HuaweiSupportProvider support;

    private List<App.InstalledAppInfo> installedAppList = null;
    private int lastInstallProgress = -1;
    private String lastInstallPackage = null;

    public HuaweiAppManager(HuaweiSupportProvider support) {
        this.support = support;
    }

    public boolean isAppInstalled(String packageName) {
        if (installedAppList == null || packageName == null || packageName.isEmpty()) {
            return false;
        }
        for (App.InstalledAppInfo appInfo : installedAppList) {
            if (packageName.equals(appInfo.packageName)) {
                return true;
            }
        }
        return false;
    }

    public List<App.InstalledAppInfo> getInstalledApps() {
        if (installedAppList == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(installedAppList);
    }

    public void setInstalledAppList(List<App.InstalledAppInfo> installedAppList) {
        this.installedAppList = installedAppList;
        handleAppList();
    }

    public void handleAppList() {
        if (this.installedAppList == null) {
            return;
        }

        final List<GBDeviceApp> gbDeviceApps = new ArrayList<>();

        for (final App.InstalledAppInfo appInfo : installedAppList) {
            final UUID uuid = UUID.nameUUIDFromBytes(appInfo.packageName.getBytes());
            GBDeviceApp gbDeviceApp = new GBDeviceApp(
                    uuid,
                    appInfo.appName,
                    "",
                    appInfo.version,
                    GBDeviceApp.Type.APP_GENERIC
            );
            gbDeviceApps.add(gbDeviceApp);
        }
        support.setGbWatchApps(gbDeviceApps);
    }

    /**
     * Handle an install report the watch sends on its own while it unpacks a bundle we uploaded.
     * The 0x28 file upload service only tells us the bytes arrived, so without this the user is
     * left with the "installation complete, 100%" notification the upload posted even when the
     * watch goes on to reject the bundle - which is what an incompatible or untrusted app does.
     */
    public void handleInstallStatus(int status, String packageName) {
        String deviceAddress = support.getDevice() != null ? support.getDevice().getAddress() : "";
        if (status <= App.AppInstallStatus.PROGRESS_MAX) {
            lastInstallProgress = status;
            if (packageName != null && !packageName.isEmpty()) {
                lastInstallPackage = packageName;
            }
            LOG.debug("Installing app {}: {}%", packageName, status);
            support.onUploadProgress(R.string.updatefirmwareoperation_update_in_progress, status, true);
            String msg = "Installing " + packageName + ": " + status + "%";
            HuaweiDevEvents.emitInstallStatus(support.getContext(), deviceAddress, packageName, status, status, "PROGRESS", msg);
            pushInstallEvent(deviceAddress, packageName, status, status, "PROGRESS", msg);
            return;
        }
        switch (status) {
            case App.AppInstallStatus.STATE_INSTALL_STARTED:
                lastInstallProgress = 0;
                lastInstallPackage = packageName;
                LOG.info("Watch started installing app {}", packageName);
                support.onUploadProgress(R.string.updatefirmwareoperation_update_in_progress, 0, true);
                emitAndPushInstall(deviceAddress, packageName, status, 0, "STARTED", "Watch started installing " + packageName);
                break;
            case App.AppInstallStatus.STATE_UNINSTALL_STARTED:
                LOG.info("Watch started removing app {}", packageName);
                emitAndPushInstall(deviceAddress, packageName, status, 0, "UNINSTALL_STARTED", "Watch started removing " + packageName);
                break;
            case App.AppInstallStatus.STATE_INSTALLED:
                LOG.info("Watch installed app {}", packageName);
                support.onUploadProgress(R.string.updatefirmwareoperation_update_complete, 100, false);
                HuaweiCustomAppRegistry.consumePendingInstallForPackage(support.getContext(), packageName);
                emitAndPushInstall(deviceAddress, packageName, status, 100, "INSTALLED", "Installed " + packageName);
                requestAppList();
                break;
            case App.AppInstallStatus.STATE_UNINSTALLED:
                LOG.info("Watch removed app {}", packageName);
                emitAndPushInstall(deviceAddress, packageName, status, 100, "UNINSTALLED", "Removed " + packageName);
                requestAppList();
                break;
            case App.AppInstallStatus.STATE_INSTALL_FAILED: {
                String hint = buildInstallFailureHint(lastInstallProgress);
                LOG.error("Watch refused to install app {} (last progress {}%): {}", packageName, lastInstallProgress, hint);
                support.onUploadProgress(R.string.updatefirmwareoperation_write_failed, 0, false);
                String text = support.getContext().getString(R.string.huawei_app_install_failed) + " (" + lastInstallProgress + "%): " + hint;
                GB.toast(support.getContext(), text, Toast.LENGTH_LONG, GB.ERROR);
                emitAndPushInstall(deviceAddress, packageName, status, lastInstallProgress, "FAILED", text);
                HuaweiCustomAppRegistry.clearPendingInstall();
                break;
            }
            case App.AppInstallStatus.STATE_UNINSTALL_FAILED:
                LOG.error("Watch failed to remove app {}", packageName);
                GB.toast(support.getContext(), R.string.huawei_app_uninstall_failed, Toast.LENGTH_LONG, GB.ERROR);
                emitAndPushInstall(deviceAddress, packageName, status, -1, "UNINSTALL_FAILED", "Uninstall failed for " + packageName);
                requestAppList();
                break;
            default:
                LOG.warn("Unknown install status {} for app {}", status, packageName);
                emitAndPushInstall(deviceAddress, packageName, status, lastInstallProgress, "UNKNOWN", "Unknown status " + status + " for " + packageName);
        }
    }

    public static String buildInstallFailureHint(int lastProgress) {
        if (lastProgress >= 0 && lastProgress < 50) {
            return "Signature/profile check failed (103 at " + lastProgress + "%): verify Developer UDID (SHA-256(SN+MAC)), bundleName, and debug .p7b profile.";
        } else if (lastProgress >= 50) {
            return "Package validation failed (103 at " + lastProgress + "%): check version.code > installed, icon_small.png/bin exists, or uninstall mismatched cert first.";
        }
        return "Watch rejected the package (103): verify Developer UDID, debug .p7b profile, version.code, and icon_small.";
    }

    private void emitAndPushInstall(String deviceAddress, String packageName, int status, int progress, String phase, String message) {
        HuaweiDevEvents.emitInstallStatus(support.getContext(), deviceAddress, packageName, status, progress, phase, message);
        HuaweiCustomAppRegistry.recordLog(support.getContext(), deviceAddress, "IN", "INSTALL", packageName, "", status, message, 0);
        pushInstallEvent(deviceAddress, packageName, status, progress, phase, message);
    }

    private void pushInstallEvent(String deviceAddress, String packageName, int status, int progress, String phase, String message) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("deviceAddress", deviceAddress == null ? "" : deviceAddress);
            obj.put("packageName", packageName == null ? "" : packageName);
            obj.put("statusCode", status);
            obj.put("progress", progress);
            obj.put("phase", phase);
            obj.put("message", message);
            HuaweiPlayBridge.pushSseEvent("install_status", obj.toString());
        } catch (Exception ignored) {
        }
    }

    public void deleteAppByPackageName(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return;
        }
        try {
            SendAppDelete sendAppDelete = new SendAppDelete(support, packageName.trim());
            sendAppDelete.doPerform();
        } catch (IOException e) {
            LOG.error("Could not delete app: {}", packageName, e);
        }
    }

    public void requestAppList() {
        if (!this.support.getDeviceState().supportsAppParams())
            return;
        try {
            GetAppNames getAppNames = new GetAppNames(support);
            getAppNames.doPerform();
        } catch (IOException e) {
            LOG.error("Error request applications list", e);
        }
    }

    public boolean startApp(UUID uuid) {
        if (this.installedAppList == null)
            return false;

        for (final App.InstalledAppInfo appInfo : installedAppList) {
            final UUID appUuid = UUID.nameUUIDFromBytes(appInfo.packageName.getBytes());
            if (appUuid.equals(uuid))
                return true;
        }
        return false;
    }

    public boolean deleteApp(UUID uuid) {
        if (this.installedAppList == null)
            return false;
        
        for (final App.InstalledAppInfo appInfo : installedAppList) {
            final UUID appUuid = UUID.nameUUIDFromBytes(appInfo.packageName.getBytes());
            if (appUuid.equals(uuid)) {
                try {
                    SendAppDelete sendAppDelete = new SendAppDelete(support, appInfo.packageName);
                    sendAppDelete.doPerform();
                } catch (IOException e) {
                    LOG.error("Could not delete app: {}", appInfo.packageName, e);
                }
                return true;
            }
        }
        return false;
    }
}
