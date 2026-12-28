/*  Copyright (C) 2015-2026 Andreas Böhler, Andreas Shimokawa, Arjan
    Schrijver, Avamander, Carsten Pfeiffer, Daniel Dakhno, Daniele Gobbetti,
    Daniel Hauck, Davis Mosenkovs, Dikay900, Dmitriy Bogdanov, Frank Slezak,
    Gabriele Monaco, Gordon Williams, ivanovlev, João Paulo Barraca, José
    Rebelo, Julien Pivotto, Kasha, keeshii, Martin, Martin Braun, Matthieu
    Baerts, mvn23, NekoBox, Nephiel, Petr Vaněk, Sebastian Kranz, Sergey
    Trofimov, Steffen Liebergeld, Taavi Eomäe, TylerWilliamson, Uwe Hermann,
    Yoran Vulker, Thomas Kuehne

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
package nodomain.freeyourgadget.gadgetbridge.service;

import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_CONNECT_COUNT;
import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_CONNECT_PARALLEL;
import static nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst.PREF_DEVICE_STRESS_TEST_DISPOSE;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_CONNECT;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_DELETE_NOTIFICATION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_DISCONNECT;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_NOTIFICATION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.ACTION_SLEEP_AS_ANDROID;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_SLEEP_AS_ANDROID_ACTION;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_CONNECT_AUTOMATIC;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_CONNECT_FIRST_TIME;
import static nodomain.freeyourgadget.gadgetbridge.model.DeviceService.EXTRA_NOTIFICATION_ID;

import android.Manifest;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import nodomain.freeyourgadget.gadgetbridge.BuildConfig;
import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.GBException;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.HeartRateUtils;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCoordinator;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.HuaweiState;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiCustomAppRegistry;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiDevEvents;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.HuaweiTactixRouter;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixOpsecController;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.tactix.TactixStore;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiLocalBridgeDelegate;
import nodomain.freeyourgadget.gadgetbridge.devices.huawei.dev.HuaweiPlayBridge;
import nodomain.freeyourgadget.gadgetbridge.externalevents.BluetoothConnectReceiver;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.service.btle.BLEScanService;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiBRSupport;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiLESupport;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p.HuaweiP2PCustomAppBridge;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.p2p.HuaweiP2PDevAssistApp;
import nodomain.freeyourgadget.gadgetbridge.service.receivers.AutoConnectIntervalReceiver;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.GBPrefs;
import nodomain.freeyourgadget.gadgetbridge.util.Prefs;

public class DeviceCommunicationService extends Service implements SharedPreferences.OnSharedPreferenceChangeListener {
    public static class DeviceStruct {
        private GBDevice device;
        private DeviceCoordinator coordinator;
        private DeviceSupport deviceSupport;

        public GBDevice getDevice() {
            return device;
        }

        public void setDevice(GBDevice device) {
            this.device = device;
        }

        public DeviceCoordinator getCoordinator() {
            return coordinator;
        }

        public void setCoordinator(DeviceCoordinator coordinator) {
            this.coordinator = coordinator;
        }

        public DeviceSupport getDeviceSupport() {
            return deviceSupport;
        }

        public void setDeviceSupport(DeviceSupport deviceSupport) {
            this.deviceSupport = deviceSupport;
        }
    }

    public static class DeviceNotFoundException extends GBException {
        private final String address;

        public DeviceNotFoundException(GBDevice device) {
            this.address = device.getAddress();
        }

        public DeviceNotFoundException(String address) {
            this.address = address;
        }

        @Nullable
        @Override
        public String getMessage() {
            return String.format("device %s not found cached", address);
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(DeviceCommunicationService.class);

    private DeviceSupportFactory mFactory;
    private final ArrayList<DeviceStruct> deviceStructs = new ArrayList<>(1);
    private final HashMap<String, ArrayList<Intent>> cachedNotifications = new HashMap<>();
    private DeviceReceiversManager deviceReceiversManager;

    private BluetoothConnectReceiver mBlueToothConnectReceiver = null;
    private AutoConnectIntervalReceiver mAutoConnectIntervalReceiver = null;

    private final HashMap<String, Long> deviceLastScannedTimestamps = new HashMap<>();

    private final int NOTIFICATIONS_CACHE_MAX = 10;  // maximum amount of notifications to cache per device while disconnected

    private final PendingSleepAsAndroidAction pendingSleepAsAndroidAction = new PendingSleepAsAndroidAction();
    private boolean allowBluetoothIntentApi = false;
    private boolean reconnectViaScan = GBPrefs.RECONNECT_SCAN_DEFAULT;

    private final String API_LEGACY_COMMAND_BLUETOOTH_CONNECT = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_CONNECT";
    private final String API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_DISCONNECT";
    private final String API_LEGACY_ACTION_DEVICE_CONNECTED = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_CONNECTED";
    private final String API_LEGACY_ACTION_DEVICE_SCANNED = "nodomain.freeyourgadget.gadgetbridge.BLUETOOTH_SCANNED";

    private void sendDeviceAPIBroadcast(String address, String action) {
        if (!allowBluetoothIntentApi) {
            LOG.debug("not sending API event due to settings");
            return;
        }
        Intent intent = new Intent(action);
        intent.putExtra("EXTRA_DEVICE_ADDRESS", address);

        sendBroadcast(intent);
    }

    private void sendDeviceConnectedBroadcast(String address) {
        sendDeviceAPIBroadcast(address, API_LEGACY_ACTION_DEVICE_CONNECTED);
    }

    BroadcastReceiver bluetoothCommandReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!allowBluetoothIntentApi) {
                LOG.error("Connection API not allowed in settings");
                return;
            }
            Bundle extras = intent.getExtras();
            if (extras == null) {
                LOG.error("no extras provided in Intent");
                return;
            }
            final String action = intent.getAction();
            if (action == null) {
                LOG.error("Action for bluetooth command is null");
                return;
            }
            String address = extras.getString("EXTRA_DEVICE_ADDRESS", "");
            if (address.isEmpty()) {
                LOG.error("no bluetooth address provided in Intent");
                return;
            }
            GBDevice targetDevice = GBApplication.app()
                    .getDeviceManager()
                    .getDeviceByAddress(address);

            if (targetDevice == null) {
                LOG.error("device {} not registered", address);
                return;
            }

            switch (action) {
                case API_LEGACY_COMMAND_BLUETOOTH_CONNECT:
                    if (isDeviceConnected(address)) {
                        LOG.info("device {} already connected", address);
                        sendDeviceConnectedBroadcast(address);

                        return;
                    }

                    LOG.info("connecting to {}", address);

                    GBApplication.deviceService(targetDevice).connect();
                    break;
                case API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT:
                    LOG.info("disconnecting from {}", address);

                    GBApplication.deviceService(targetDevice).disconnect();
                    break;
            }
        }
    };

    public static boolean isRunning(final Context context) {
        final ActivityManager manager = (ActivityManager) context.getSystemService(ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        for (ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
            if (DeviceCommunicationService.class.getName().equals(service.service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    public DeviceCommunicationService() {

    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (GBDevice.ACTION_DEVICE_CHANGED.equals(action)) {
                GBDevice device = intent.getParcelableExtra(GBDevice.EXTRA_DEVICE);
                if (device == null) {
                    // Should never happen
                    LOG.error("Got ACTION_DEVICE_CHANGED without device");
                    return;
                }

                // create a new instance of the changed devices coordinator, in case it's capabilities changed
                DeviceStruct cachedStruct = getDeviceStructOrNull(device);
                if (cachedStruct != null) {
                    cachedStruct.setDevice(device);
                    DeviceCoordinator newCoordinator = device.getDeviceCoordinator();
                    cachedStruct.setCoordinator(newCoordinator);
                }
                updateReceiversState();

                GBDevice.DeviceUpdateSubject subject = (GBDevice.DeviceUpdateSubject) intent.getSerializableExtra(GBDevice.EXTRA_UPDATE_SUBJECT);

                if (subject == GBDevice.DeviceUpdateSubject.DEVICE_STATE && device.isInitialized()) {
                    //Store the time the device was initialized for optional sorting in Control Center
                    GBApplication.getDeviceSpecificSharedPrefs(device.getAddress())
                            .edit()
                            .putLong(GBPrefs.LAST_CONNECTED_TS, System.currentTimeMillis())
                            .apply();
                    // One watch at a time: nobody else keeps searching for the phone.
                    abortOtherConnections(device, false);
                    sendDeviceConnectedBroadcast(device.getAddress());
                    sendCachedNotifications(device);
                    sendPendingSleepAsAndroidAction(device);
                } else if (subject == GBDevice.DeviceUpdateSubject.DEVICE_STATE && (device.getState() == GBDevice.State.SCANNED)) {
                    sendDeviceAPIBroadcast(device.getAddress(), API_LEGACY_ACTION_DEVICE_SCANNED);
                }
            } else if (BLEScanService.EVENT_DEVICE_FOUND.equals(action)) {
                String deviceAddress = intent.getStringExtra(BLEScanService.EXTRA_DEVICE_ADDRESS);

                GBDevice target = GBApplication
                        .app()
                        .getDeviceManager()
                        .getDeviceByAddress(deviceAddress);

                if (target == null) {
                    LOG.error("onReceive: device not found");
                    return;
                }

                if (!target.getDeviceCoordinator().isConnectable()) {
                    int actualRSSI = intent.getIntExtra(BLEScanService.EXTRA_RSSI, 0);
                    Prefs prefs = new Prefs(
                            GBApplication.getDeviceSpecificSharedPrefs(target.getAddress())
                    );
                    long timeoutSeconds = prefs.getLong("devicesetting_scannable_debounce", 60);
                    long minimumUnseenSeconds = prefs.getLong("devicesetting_scannable_unseen", 0);
                    int thresholdRSSI = prefs.getInt("devicesetting_scannable_rssi", -100);

                    if (actualRSSI < thresholdRSSI) {
                        LOG.debug("ignoring {} since RSSI is too low ({} < {})", deviceAddress, actualRSSI, thresholdRSSI);
                        return;
                    }

                    Long lastSeenTimestamp = deviceLastScannedTimestamps.get(deviceAddress);
                    deviceLastScannedTimestamps.put(deviceAddress, System.currentTimeMillis());

                    if (lastSeenTimestamp != null) {
                        long secondsSince = (System.currentTimeMillis() - lastSeenTimestamp) / 1000;
                        if (secondsSince < minimumUnseenSeconds) {
                            LOG.debug("ignoring {}, since only {} seconds passed (< {})", deviceAddress, secondsSince, minimumUnseenSeconds);
                            return;
                        }
                    }

                    target.setUpdateState(GBDevice.State.SCANNED, DeviceCommunicationService.this);
                    new Handler().postDelayed(() -> {
                        if (target.getState() != GBDevice.State.SCANNED) {
                            return;
                        }
                        deviceLastScannedTimestamps.put(target.getAddress(), System.currentTimeMillis());
                        target.setUpdateState(GBDevice.State.WAITING_FOR_SCAN, DeviceCommunicationService.this);
                    }, timeoutSeconds * 1000);
                    return;
                }

                connectToDevice(target, false, true);
            }
        }
    };

    private void updateReceiversState() {
        boolean enableReceivers = false;
        boolean anyDeviceInitialized = false;
        List<GBDevice> devicesWithCalendar = new ArrayList<>();

        DeviceReceiversManager.FeatureSet features = new DeviceReceiversManager.FeatureSet();

        for (DeviceStruct struct : deviceStructs) {
            final GBDevice device = struct.getDevice();
            DeviceSupport deviceSupport = struct.getDeviceSupport();
            if ((deviceSupport != null && deviceSupport.useAutoConnect()) || isDeviceInitialized(device)) {
                enableReceivers = true;
            }
            if (isDeviceInitialized(device)) {
                anyDeviceInitialized = true;
            }

            DeviceCoordinator coordinator = struct.getCoordinator();
            if (coordinator != null) {
                features.logicalOr(coordinator, device);
                if (coordinator.supportsCalendarEvents(device)) {
                    devicesWithCalendar.add(device);
                }
            }
        }
        deviceReceiversManager.setReceiversEnableState(enableReceivers, anyDeviceInitialized, features, devicesWithCalendar);
    }

    private void registerInternalReceivers() {
        IntentFilter localFilter = new IntentFilter();
        localFilter.addAction(GBDevice.ACTION_DEVICE_CHANGED);
        localFilter.addAction(BLEScanService.EVENT_DEVICE_FOUND);
        //noinspection deprecation
        LocalBroadcastManager.getInstance(this).registerReceiver(mReceiver, localFilter);

        IntentFilter huaweiDevFilter = new IntentFilter();
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_DEV_ASSIST_INSTALL);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_DEV_ASSIST_UNINSTALL);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_STANDARD_APP_INSTALL);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_STANDARD_APP_UNINSTALL);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_WATCHFACE_OVERWRITE_INSTALL);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_P2P_SEND);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_P2P_PING);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_P2P_SEND_FILE);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_LOCAL_SERVER_REFRESH);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_PUSH_TILE);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_PUSH_PACK);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_SYNC_WPS);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_APPLY_NVG);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_APPLY_STEALTH);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_PUSH_TIMER);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_PUSH_CFG);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_KILL_SWITCH);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_SYS_SET);
        huaweiDevFilter.addAction(HuaweiDevEvents.CMD_TACTIX_PUSH_GPS_TIME);
        LocalBroadcastManager.getInstance(this).registerReceiver(huaweiDevInternalReceiver, huaweiDevFilter);
    }

    private void registerExternalReceivers() {
        mBlueToothConnectReceiver = new BluetoothConnectReceiver(this);
        ContextCompat.registerReceiver(this, mBlueToothConnectReceiver, new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), ContextCompat.RECEIVER_EXPORTED);

        mAutoConnectIntervalReceiver = new AutoConnectIntervalReceiver(this);
        ContextCompat.registerReceiver(this, mAutoConnectIntervalReceiver, new IntentFilter("GB_RECONNECT"), ContextCompat.RECEIVER_EXPORTED);

        IntentFilter bluetoothCommandFilter = new IntentFilter();
        bluetoothCommandFilter.addAction(API_LEGACY_COMMAND_BLUETOOTH_CONNECT);
        bluetoothCommandFilter.addAction(API_LEGACY_COMMAND_BLUETOOTH_DISCONNECT);
        ContextCompat.registerReceiver(this, bluetoothCommandReceiver, bluetoothCommandFilter, ContextCompat.RECEIVER_EXPORTED);

        IntentFilter huaweiP2PFilter = new IntentFilter();
        huaweiP2PFilter.addAction(HuaweiDevEvents.ACTION_EXT_P2P_SEND);
        huaweiP2PFilter.addAction(HuaweiDevEvents.ACTION_EXT_P2P_PING);
        huaweiP2PFilter.addAction(HuaweiDevEvents.ACTION_EXT_P2P_SEND_FILE);
        ContextCompat.registerReceiver(this, huaweiP2PExternalReceiver, huaweiP2PFilter, ContextCompat.RECEIVER_EXPORTED);

        deviceReceiversManager.registerReceivers();
    }

    @Override
    public void onCreate() {
        LOG.debug("DeviceCommunicationService is being created");
        super.onCreate();
        logLastExitReason();
        mFactory = new DeviceSupportFactory(this);
        deviceReceiversManager = new DeviceReceiversManager(this);

        registerInternalReceivers();
        registerExternalReceivers();

        if (hasPrefs()) {
            getPrefs().getPreferences().registerOnSharedPreferenceChangeListener(this);
            allowBluetoothIntentApi = getPrefs().getBoolean(GBPrefs.PREF_ALLOW_INTENT_API, false);
            reconnectViaScan = getPrefs().getAutoReconnectByScan();
        }

        startForeground();
        updateReceiversState();
        refreshHuaweiLocalServer();
        if (reconnectViaScan || anyDeviceRequiresScanReconnect()) {
            scanAllDevices();

            Intent scanServiceIntent = new Intent(this, BLEScanService.class);
            startService(scanServiceIntent);
        }
    }

    /**
     * Whether any paired device forces scan-based reconnection (see
     * {@link DeviceCoordinator#getAlwaysScanReconnect()}), so the reconnect scan must run even when
     * the global "reconnect by scan" preference is off.
     */
    private boolean anyDeviceRequiresScanReconnect() {
        for (final GBDevice device : GBApplication.app().getDeviceManager().getDevices()) {
            if (device.getDeviceCoordinator().getAlwaysScanReconnect()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A process killed by the system writes nothing to the log, so record why the previous one
     * ended.
     */
    private void logLastExitReason() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return;
        }
        final ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) {
            return;
        }
        try {
            final List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(getPackageName(), 0, 1);
            if (!exits.isEmpty()) {
                final ApplicationExitInfo exit = exits.get(0);
                LOG.info("Previous process exit: reason={} status={} importance={} at {} ({})",
                        exit.getReason(), exit.getStatus(), exit.getImportance(),
                        new Date(exit.getTimestamp()), exit.getDescription());
            }
        } catch (final Exception e) {
            LOG.warn("Failed to read the previous process exit reason", e);
        }
    }

    private void scanAllDevices() {
        List<GBDevice> devices = GBApplication.app().getDeviceManager().getDevices();
        final String lastUsed = lastUsedAddress();
        for (GBDevice device : devices) {
            if (!device.getDeviceCoordinator().getConnectionType().usesBluetoothLE()) {
                continue;
            }
            // When scan reconnection is off globally, only devices that force it (on-demand Casio
            // watches) are reconnected by scan; every other BLE device keeps its usual path.
            if (!reconnectViaScan && !device.getDeviceCoordinator().getAlwaysScanReconnect()) {
                continue;
            }
            if (device.getState() != GBDevice.State.NOT_CONNECTED) {
                continue;
            }
            if (device.getDeviceCoordinator().isConnectable()
                    && !ConnectionPolicy.allowAutomatic(device.getAddress(), lastUsed, otherStates(device))) {
                // Only the last used watch is searched for, and not while another one is active.
                continue;
            }
            boolean shouldAutoConnect = getPrefs().getAutoReconnect(device);
            if (!shouldAutoConnect) {
                continue;
            }
            createDeviceStruct(device);
            device.setUpdateState(GBDevice.State.WAITING_FOR_SCAN, this);
        }
    }

    /** Address of the watch that may be reconnected automatically (the most recently connected). */
    @Nullable
    private String lastUsedAddress() {
        final List<ConnectionPolicy.Candidate> candidates = new ArrayList<>();
        final GBPrefs prefs = getPrefs();
        for (final GBDevice d : GBApplication.app().getDeviceManager().getDevices()) {
            if (!d.getDeviceCoordinator().isConnectable() || !prefs.getAutoReconnect(d)) {
                continue;
            }
            final long ts = GBApplication.getDeviceSpecificSharedPrefs(d.getAddress())
                    .getLong(GBPrefs.LAST_CONNECTED_TS, 0L);
            candidates.add(new ConnectionPolicy.Candidate(d.getAddress(), ts));
        }
        return ConnectionPolicy.pickLastUsed(candidates);
    }

    private List<GBDevice.State> otherStates(final GBDevice device) {
        final List<GBDevice.State> states = new ArrayList<>();
        for (final GBDevice d : GBApplication.app().getDeviceManager().getDevices()) {
            if (!d.getAddress().equals(device.getAddress()) && d.getDeviceCoordinator().isConnectable()) {
                states.add(d.getState());
            }
        }
        return states;
    }

    /**
     * Stops every other watch from searching for (or holding) the phone. With
     * {@code includeConnected} also drops watches that are already connected, which is what an
     * explicit connect to another watch means. Non-connectable (scan-only) devices are left alone.
     */
    private void abortOtherConnections(final GBDevice keep, final boolean includeConnected) {
        boolean changed = false;
        for (final GBDevice other : new ArrayList<>(GBApplication.app().getDeviceManager().getDevices())) {
            if (other.getAddress().equals(keep.getAddress()) || !other.getDeviceCoordinator().isConnectable()) {
                continue;
            }
            final GBDevice.State state = other.getState();
            final boolean abort = includeConnected
                    ? state != GBDevice.State.NOT_CONNECTED
                    : ConnectionPolicy.isSearching(state);
            if (!abort) {
                continue;
            }
            LOG.info("aborting connection to {} ({}), {} is now the active watch",
                    other.getAddress(), state, keep.getAddress());
            try {
                removeDeviceSupport(other);
            } catch (final DeviceNotFoundException e) {
                LOG.debug("no device support to abort for {}", other.getAddress());
            }
            other.setState(GBDevice.State.NOT_CONNECTED);
            other.sendDeviceUpdateIntent(this);
            changed = true;
        }
        if (changed) {
            updateReceiversState();
        }
    }

    private DeviceStruct createDeviceStruct(GBDevice target) {
        DeviceStruct registeredStruct = new DeviceStruct();
        registeredStruct.setDevice(target);
        registeredStruct.setCoordinator(target.getDeviceCoordinator());
        deviceStructs.add(registeredStruct);
        return registeredStruct;
    }

    private void connectToDevice(@Nullable final GBDevice device, final boolean firstTime, final boolean automatic) {
        final List<GBDevice> gbDevs = new ArrayList<>(2);
        final boolean fromExtra;
        // Asked for by the user (UI): bypasses the one-watch policy and takes over the connection.
        final boolean userInitiated = device != null && !automatic;

        final GBPrefs prefs = getPrefs();

        if (device != null) {
            gbDevs.add(device);
            fromExtra = userInitiated;
        } else {
            fromExtra = false;
            List<GBDevice> gbAllDevs = GBApplication.app().getDeviceManager().getDevices();

            if (gbAllDevs != null && !gbAllDevs.isEmpty()) {
                if (prefs.getBoolean(GBPrefs.RECONNECT_ONLY_TO_CONNECTED, true)) {
                    Set<String> lastDeviceAddresses = prefs.getStringSet(GBPrefs.LAST_DEVICE_ADDRESSES, Collections.emptySet());

                    if (lastDeviceAddresses != null && !lastDeviceAddresses.isEmpty()) {
                        for (final GBDevice gbDev : gbAllDevs) {
                            // TODO volatile address
                            if (lastDeviceAddresses.contains(gbDev.getAddress())) {
                                gbDevs.add(gbDev);
                            }
                        }
                    }
                } else {
                    gbDevs.addAll(gbAllDevs);
                }
            }
        }

        if (gbDevs.isEmpty()) {
            LOG.warn("No devices to connect to");
            return;
        }

        for (final GBDevice gbDevice : gbDevs) {
            final String deviceAddress = gbDevice.getAddress();

            LOG.debug("Will attempt to connect to {}", gbDevice);

            if (!userInitiated && gbDevice.getDeviceCoordinator().isConnectable()
                    && !ConnectionPolicy.allowAutomatic(deviceAddress, lastUsedAddress(), otherStates(gbDevice))) {
                LOG.debug("connectToDevice - {} skipped: not the last used watch or another one is active",
                        deviceAddress);
                continue;
            }

            if (!gbDevice.getDeviceCoordinator().isConnectable()) {
                // we cannot connect to beacons, skip this device
                LOG.debug("connectToDevice - {} isn't connectable", deviceAddress);
                if (fromExtra) {
                    GB.toast("Cannot connect to Scannable Device", Toast.LENGTH_SHORT, GB.INFO);
                }
                continue;
            }

            final boolean autoReconnect;
            if (prefs != null && prefs.getPreferences() != null) {
                autoReconnect = prefs.getAutoReconnect(gbDevice);
                if (!fromExtra && !autoReconnect) {
                    LOG.debug("connectToDevice - {} neither from extra nor auto reconnect (1)",
                            deviceAddress);
                    continue;
                }

                final Set<String> lastDeviceAddresses = new HashSet<>(prefs.getStringSet(GBPrefs.LAST_DEVICE_ADDRESSES, Collections.emptySet()));

                if (!lastDeviceAddresses.contains(deviceAddress)) {
                    lastDeviceAddresses.add(deviceAddress);
                    prefs.getPreferences().edit().putStringSet(GBPrefs.LAST_DEVICE_ADDRESSES, lastDeviceAddresses).apply();
                }
            } else {
                autoReconnect = GBPrefs.AUTO_RECONNECT_DEFAULT;
            }

            if (!fromExtra && !autoReconnect) {
                LOG.debug("connectToDevice - {} neither from extra nor auto reconnect (2)",
                        deviceAddress);
                continue;
            }

            if (userInitiated && gbDevice.getDeviceCoordinator().isConnectable()) {
                abortOtherConnections(gbDevice, true);
            }

            DeviceStruct registeredStruct = getDeviceStructOrNull(gbDevice);
            if (registeredStruct == null) {
                LOG.debug("connectToDevice - {} create new device struct", deviceAddress);
                registeredStruct = createDeviceStruct(gbDevice);
            }

            try {
                DeviceSupport deviceSupport = registeredStruct.getDeviceSupport();

                if (deviceSupport != null) {
                    if (deviceSupport.isConnected()) {
                        LOG.debug("connectToDevice - {} device support is already connected",
                                deviceAddress);
                        continue;
                    }

                    if (deviceSupport.isConnecting()) {
                        LOG.debug("connectToDevice - {} device support is already isConnecting",
                                deviceAddress);
                        continue;
                    }
                }

                if (deviceSupport != null && !deviceSupport.canReconnect()) {
                    try {
                        LOG.debug("connectToDevice - {} dispose device support", deviceAddress);
                        if (BuildConfig.DEBUG) {
                            stressTestDispose(deviceSupport);
                        } else {
                            deviceSupport.dispose();
                        }
                    } catch (final Exception e) {
                        LOG.error("connectToDevice - {} failed to dispose device support",
                                deviceAddress, e);
                    }
                    deviceSupport = null;
                }

                final boolean createSupport = (deviceSupport == null);
                if (createSupport) {
                    LOG.debug("connectToDevice - create new device support for {} ({})", deviceAddress, gbDevice.getType());
                    deviceSupport = mFactory.createDeviceSupport(gbDevice);
                    LOG.debug("connectToDevice - created {} for {}", deviceSupport != null ? deviceSupport.getClass().getSimpleName() : "(null)", deviceAddress);
                    registeredStruct.setDeviceSupport(deviceSupport);
                }

                if (deviceSupport != null) {
                    try {
                        final boolean connected;
                        if (firstTime) {
                            connected = deviceSupport.connectFirstTime();
                        } else {
                            deviceSupport.setAutoReconnect(autoReconnect);
                            deviceSupport.setScanReconnect(reconnectViaScan
                                    || gbDevice.getDeviceCoordinator().getAlwaysScanReconnect());
                            if (gbDevice.getDeviceCoordinator().getAlwaysScanReconnect()) {
                                // Ensure the reconnect scan runs so this watch is caught the moment
                                // it advertises again, even if it was paired after the service start.
                                startService(new Intent(this, BLEScanService.class));
                            }
                            if (BuildConfig.DEBUG) {
                                connected = stressTestConnect(deviceSupport);
                            } else {
                                connected = deviceSupport.connect();
                            }
                        }
                        LOG.debug("connectToDevice - {} connected:{} firstTime:{}", deviceAddress,
                                connected, firstTime);
                    } catch (Exception e) {
                        try {
                            deviceSupport.dispose();
                        } catch (Exception ignored) {
                        }
                        registeredStruct.setDeviceSupport(null);
                        throw e;
                    }
                } else {
                    // no device found, check transport availability and warn
                    final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                    if (adapter == null) {
                        GB.toast(this, getString(R.string.bluetooth_is_not_supported_), Toast.LENGTH_SHORT, GB.WARN);
                    } else if (!adapter.isEnabled()) {
                        GB.toast(this, getString(R.string.bluetooth_is_disabled_), Toast.LENGTH_SHORT, GB.WARN);
                    } else {
                        GB.toast(this, getString(R.string.cannot_connect, "Can't create device support"), Toast.LENGTH_SHORT, GB.ERROR);
                    }
                }
            } catch (Exception e) {
                LOG.warn("exception in connectToDevice for {}", deviceAddress, e);
                GB.toast(this, getString(R.string.cannot_connect, e.getLocalizedMessage()), Toast.LENGTH_SHORT, GB.ERROR, e);
            }

            registeredStruct.getDevice().sendDeviceUpdateIntent(this);
        }
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            // The system restarting the service after the process died: reconnect what was
            // connected then, as the notification's reconnect action does.
            LOG.info("no intent, reconnecting");
            connectToDevice(null, false, true);
            return START_STICKY;
        }

        String action = intent.getAction();

        if (action == null) {
            LOG.info("no action");
            return START_STICKY;
        }

        // when we get past this, we should have valid mDeviceSupport and mGBDevice instances

        GBDevice targetDevice = intent.getParcelableExtra(GBDevice.EXTRA_DEVICE);

        LOG.debug("Service startcommand: {}{}", action, targetDevice != null ? " (" + targetDevice.getAddress() + ")" : "");

        switch (action) {
            case ACTION_CONNECT:
                boolean firstTime = intent.getBooleanExtra(EXTRA_CONNECT_FIRST_TIME, false);
                final boolean automatic = intent.getBooleanExtra(EXTRA_CONNECT_AUTOMATIC, false);
                connectToDevice(targetDevice, firstTime, automatic);
                break;
            default:
                ArrayList<GBDevice> targetedDevices = new ArrayList<>();
                if (targetDevice != null) {
                    targetedDevices.add(targetDevice);
                } else if (ACTION_SLEEP_AS_ANDROID.equals(action)) {
                    final GBDevice saaDevice = getSleepAsAndroidDevice();
                    if (saaDevice == null) {
                        LOG.debug("No device configured for Sleep as Android, dropping {}", action);
                    } else if (hasLiveLink(saaDevice)) {
                        targetedDevices.add(saaDevice);
                    } else {
                        connectForSleepAsAndroid(intent, saaDevice);
                    }
                } else {
                    for (GBDevice device : getGBDevices()) {
                        if (isDeviceInitialized(device)) {
                            targetedDevices.add(device);
                        } else if (isDeviceReconnecting(device) && action.equals(ACTION_NOTIFICATION) && GBApplication.getPrefs().getBoolean("notification_cache_while_disconnected", false)) {
                            if (!cachedNotifications.containsKey(device.getAddress())) {
                                cachedNotifications.put(device.getAddress(), new ArrayList<>());
                            }
                            ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
                            notifCache.add(intent);
                            if (notifCache.size() > NOTIFICATIONS_CACHE_MAX) {
                                // remove the oldest notification if the maximum is reached
                                notifCache.remove(0);
                            }
                        } else if (action.equals(ACTION_DELETE_NOTIFICATION)) {
                            ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
                            if (notifCache != null) {
                                int notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1);
                                ArrayList<Intent> toRemove = new ArrayList<>();
                                for (Intent cached : notifCache) {
                                    if (notifId == cached.getIntExtra(EXTRA_NOTIFICATION_ID, -1)) {
                                        toRemove.add(cached);
                                    }
                                }
                                notifCache.removeAll(toRemove);
                            }
                        } else if (action.equals(ACTION_DISCONNECT) && device.getState() != GBDevice.State.NOT_CONNECTED) {
                            targetedDevices.add(device);
                        }
                    }
                }
                for (GBDevice device1 : targetedDevices) {
                    try {
                        handleAction(intent, action, device1);
                    } catch (DeviceNotFoundException e) {
                        LOG.warn("exception in onStartCommand", e);
                    } catch (Exception e) {
                        LOG.error("An exception was raised while handling the action {} for the device {}: ", action, device1, e);
                    }
                }
                break;
        }
        return START_STICKY;
    }

    private void handleAction(Intent intent, String action, GBDevice device) throws DeviceNotFoundException {
        if (ACTION_DISCONNECT.equals(intent.getAction())) {
            try {
                removeDeviceSupport(device);
            } catch (DeviceNotFoundException e) {
                LOG.error("Trying to disconnect unknown device: ", e);
            }
            device.setState(GBDevice.State.NOT_CONNECTED);
            device.sendDeviceUpdateIntent(this);
            updateReceiversState();
            return;
        }

        DeviceActionHandler.handle(
                device,
                getDeviceSupport(device),
                this,
                intent,
                action
        );
    }

    private void removeDeviceSupport(GBDevice device) throws DeviceNotFoundException {
        DeviceStruct struct = getDeviceStruct(device);
        DeviceSupport support = struct.getDeviceSupport();
        if (support != null) {
            if (BuildConfig.DEBUG) {
                stressTestDispose(support);
            } else {
                support.dispose();
            }
        }
        struct.setDeviceSupport(null);
    }

    private DeviceStruct getDeviceStructOrNull(GBDevice device) {
        DeviceStruct deviceStruct = null;
        try {
            deviceStruct = getDeviceStruct(device);
        } catch (DeviceNotFoundException e) {
            LOG.warn("exception in getDeviceStructOrNull", e);
        }
        return deviceStruct;
    }

    public DeviceStruct getDeviceStruct(GBDevice device) throws DeviceNotFoundException {
        if (device == null) {
            throw new DeviceNotFoundException("null");
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().equals(device)) {
                return struct;
            }
        }
        throw new DeviceNotFoundException(device);
    }

    public GBDevice getDeviceByAddress(String deviceAddress) throws DeviceNotFoundException {
        if (deviceAddress == null) {
            throw new DeviceNotFoundException(deviceAddress);
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().equals(deviceAddress)) {
                return struct.getDevice();
            }
        }
        throw new DeviceNotFoundException(deviceAddress);
    }

    public GBDevice getDeviceByAddressOrNull(String deviceAddress) {
        GBDevice device = null;
        try {
            device = getDeviceByAddress(deviceAddress);
        } catch (DeviceNotFoundException e) {
            LOG.warn("exception in getDeviceByAddressOrNull", e);
        }
        return device;
    }

    private DeviceSupport getDeviceSupport(GBDevice device) throws DeviceNotFoundException {
        if (device == null) {
            throw new DeviceNotFoundException("null");
        }
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().equals(device)) {
                DeviceSupport support = struct.getDeviceSupport();
                if (support == null)
                    throw new DeviceNotFoundException(device);

                return support;
            }
        }
        throw new DeviceNotFoundException(device);
    }

    private void startForeground() {
        GB.createNotificationChannels(this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_DENIED)
                return;

            ServiceCompat.startForeground(this, GB.NOTIFICATION_ID, GB.createNotification(getString(R.string.gadgetbridge_running), this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            ServiceCompat.startForeground(this, GB.NOTIFICATION_ID, GB.createNotification(getString(R.string.gadgetbridge_running), this), 0);
        }
    }

    private boolean isDeviceConnected(String deviceAddress) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(deviceAddress) == 0) {
                return struct.getDevice().isConnected();
            }
        }
        return false;
    }

    private boolean isDeviceInitialized(GBDevice device) {
        return isDeviceInitialized(device.getAddress());
    }

    private boolean isDeviceInitialized(String deviceAddress) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(deviceAddress) == 0) {
                return struct.getDevice().isInitialized();
            }
        }
        return false;
    }

    /**
     * Whether commands sent to a device would actually reach it.
     * <p>
     * {@link GBDevice#isInitialized()} also accepts {@link GBDevice.State#SCANNED}, which a device
     * sits in for seconds at a time while it is being scanned for, with no link to send anything
     * over. That is close enough for actions the user retries by hand, but not for one Sleep as
     * Android sends once and expects the wearable to act on.
     */
    private boolean hasLiveLink(GBDevice device) {
        for (DeviceStruct struct : deviceStructs) {
            if (struct.getDevice().getAddress().compareToIgnoreCase(device.getAddress()) == 0) {
                return struct.getDevice().getState().equalsOrHigherThan(GBDevice.State.INITIALIZED);
            }
        }
        return false;
    }

    private boolean isDeviceReconnecting(GBDevice device) {
        if ((device = getDeviceByAddressOrNull(device.getAddress())) != null) {
            return device.getState().equalsOrHigherThan(GBDevice.State.NOT_CONNECTED);
        }
        return false;
    }

    private void sendCachedNotifications(GBDevice device) {
        ArrayList<Intent> notifCache = cachedNotifications.get(device.getAddress());
        if (notifCache == null) return;
        try {
            while (!notifCache.isEmpty()) {
                handleAction(notifCache.remove(0), ACTION_NOTIFICATION, device);
            }
        } catch (DeviceNotFoundException e) {
            LOG.error("Error while sending cached notifications to {}", device.getAliasOrName(), e);
        }
    }

    @Nullable
    private GBDevice getSleepAsAndroidDevice() {
        final String address = GBApplication.getPrefs().getString(GBPrefs.SLEEP_AS_ANDROID_DEVICE, "");
        if (address.isEmpty()) {
            return null;
        }
        // Every known device is searched, not only the ones this service currently holds: those
        // cover connected devices and Bluetooth LE reconnect candidates, so a disconnected
        // wearable would never be found and so could never be connected on demand.
        final List<GBDevice> devices = GBApplication.app().getDeviceManager().getDevices();
        if (devices == null) {
            return null;
        }
        for (final GBDevice device : devices) {
            if (address.equals(device.getAddress())) {
                return device;
            }
        }
        return null;
    }

    /**
     * Sleep as Android starts tracking and rings its alarms whether or not the wearable happens to
     * be connected, so a disconnected provider is connected on demand. The connect is driven by the
     * held action, or by CHECK_CONNECTED when nothing is held, so an unreachable wearable is tried
     * once per hold window rather than once per action Sleep as Android sends. A device whose
     * auto-reconnect is off is never connected this way: {@link #connectToDevice} would otherwise
     * connect it anyway, as for a connect the user asked for.
     */
    private void connectForSleepAsAndroid(final Intent intent, final GBDevice device) {
        final String saaAction = intent.getStringExtra(EXTRA_SLEEP_AS_ANDROID_ACTION);

        if (pendingSleepAsAndroidAction.cancels(saaAction)) {
            LOG.debug("Sleep as Android action {} cancels whatever is held", saaAction);
            return;
        }

        if (!getPrefs().getAutoReconnect(device)) {
            LOG.debug("Dropping Sleep as Android action {}, auto-reconnect is off for {}", saaAction, device.getAliasOrName());
            return;
        }

        final boolean connectInFlight = pendingSleepAsAndroidAction.isPending();

        if (!pendingSleepAsAndroidAction.store(intent, device.getAddress())) {
            if (!connectInFlight && pendingSleepAsAndroidAction.wakes(saaAction)) {
                LOG.info("Connecting to {}, Sleep as Android is looking for it", device.getAliasOrName());
                connectToDevice(device, false, false);
                return;
            }
            LOG.debug("Dropping Sleep as Android action {}, {} is not connected", saaAction, device.getAliasOrName());
            return;
        }

        if (connectInFlight) {
            LOG.debug("Sleep as Android action {} takes over the connect already in flight", saaAction);
            return;
        }

        LOG.info("Connecting to {} to replay Sleep as Android action {}", device.getAliasOrName(), saaAction);
        connectToDevice(device, false, false);
    }

    private void sendPendingSleepAsAndroidAction(final GBDevice device) {
        if (!hasLiveLink(device)) {
            return;
        }

        if (device.getAddress().equals(getPrefs().getString(GBPrefs.SLEEP_AS_ANDROID_DEVICE, ""))) {
            pendingSleepAsAndroidAction.linkUp();
        }

        final Intent pending = pendingSleepAsAndroidAction.take(device.getAddress());
        if (pending == null) {
            return;
        }

        try {
            handleAction(pending, ACTION_SLEEP_AS_ANDROID, device);
        } catch (final Exception e) {
            LOG.error("Error while replaying Sleep as Android action to {}", device.getAliasOrName(), e);
        }
    }

    @Override
    public void onDestroy() {
        if (hasPrefs()) {
            getPrefs().getPreferences().unregisterOnSharedPreferenceChangeListener(this);
        }

        LOG.debug("DeviceCommunicationService is being destroyed");
        super.onDestroy();

        LocalBroadcastManager.getInstance(this).unregisterReceiver(mReceiver);
        LocalBroadcastManager.getInstance(this).unregisterReceiver(huaweiDevInternalReceiver);
        HuaweiPlayBridge.stopLocalServer();
        deviceReceiversManager.onDestroy();

        unregisterReceiver(mBlueToothConnectReceiver);
        mBlueToothConnectReceiver = null;

        unregisterReceiver(mAutoConnectIntervalReceiver);
        mAutoConnectIntervalReceiver.destroy();
        mAutoConnectIntervalReceiver = null;

        for (GBDevice device : getGBDevices()) {
            try {
                removeDeviceSupport(device);
            } catch (DeviceNotFoundException e) {
                LOG.warn("exception in onDestroy", e);
            }
        }
        GB.removeNotification(GB.NOTIFICATION_ID, this); // need to do this because the updated notification won't be cancelled when service stops

        unregisterReceiver(bluetoothCommandReceiver);
        unregisterReceiver(huaweiP2PExternalReceiver);
    }

    @Nullable
    public static HuaweiSupportProvider unwrapHuaweiSupportProvider(@Nullable DeviceSupport support) {
        DeviceSupport current = support;
        int depth = 0;
        while (current instanceof ServiceDeviceSupport && depth < 8) {
            current = ((ServiceDeviceSupport) current).getDelegate();
            depth++;
        }
        if (current instanceof HuaweiBRSupport) {
            return ((HuaweiBRSupport) current).getSupportProvider();
        }
        if (current instanceof HuaweiLESupport) {
            return ((HuaweiLESupport) current).getSupportProvider();
        }
        return null;
    }

    @Nullable
    private HuaweiSupportProvider findHuaweiSupportProvider(@Nullable String deviceAddress) {
        HuaweiSupportProvider fallback = null;
        for (DeviceStruct struct : deviceStructs) {
            HuaweiSupportProvider sp = unwrapHuaweiSupportProvider(struct.getDeviceSupport());
            if (sp == null) {
                continue;
            }
            GBDevice dev = struct.getDevice();
            if (deviceAddress != null && !deviceAddress.isEmpty() && dev != null && deviceAddress.equalsIgnoreCase(dev.getAddress())) {
                return sp;
            }
            if (fallback == null || (dev != null && dev.isInitialized())) {
                fallback = sp;
            }
        }
        return fallback;
    }

    private final BroadcastReceiver huaweiDevInternalReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) {
                return;
            }
            if (HuaweiDevEvents.CMD_LOCAL_SERVER_REFRESH.equals(action)) {
                refreshHuaweiLocalServer();
                return;
            }
            String deviceAddress = intent.getStringExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS);
            HuaweiSupportProvider sp = findHuaweiSupportProvider(deviceAddress);
            if (sp == null) {
                HuaweiDevEvents.emitDevAssistStatus(context, deviceAddress, "", -1, 0, "ERROR", "No connected Huawei watch found");
                return;
            }
            switch (action) {
                case HuaweiDevEvents.CMD_DEV_ASSIST_INSTALL: {
                    HuaweiP2PDevAssistApp devAssist = sp.getHuaweiP2PDevAssistApp();
                    if (devAssist == null) {
                        HuaweiDevEvents.emitDevAssistStatus(context, deviceAddress, "", -1, 0, "ERROR", "DevEco P2P service is not registered yet (reconnect watch)");
                        return;
                    }
                    String uriStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_URI);
                    String pathStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_PATH);
                    Uri uri = uriStr != null && !uriStr.isEmpty() ? Uri.parse(uriStr)
                            : (pathStr != null && !pathStr.isEmpty() ? Uri.fromFile(new File(pathStr)) : null);
                    if (uri != null) {
                        devAssist.installDevApp(uri);
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_DEV_ASSIST_UNINSTALL: {
                    HuaweiP2PDevAssistApp devAssist = sp.getHuaweiP2PDevAssistApp();
                    String pkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PACKAGE_NAME);
                    if (devAssist == null) {
                        HuaweiDevEvents.emitDevAssistStatus(context, deviceAddress, pkg, -1, 0, "ERROR", "DevEco P2P service is not registered yet");
                        return;
                    }
                    devAssist.uninstallDevApp(pkg);
                    break;
                }
                case HuaweiDevEvents.CMD_STANDARD_APP_INSTALL: {
                    String uriStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_URI);
                    if (uriStr != null && !uriStr.isEmpty()) {
                        sp.onInstallApp(Uri.parse(uriStr), new Bundle());
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_STANDARD_APP_UNINSTALL: {
                    String pkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PACKAGE_NAME);
                    if (pkg != null && !pkg.trim().isEmpty()) {
                        sp.getHuaweiAppManager().deleteAppByPackageName(pkg.trim());
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_WATCHFACE_OVERWRITE_INSTALL: {
                    String uriStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_URI);
                    String overwrite = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCHFACE_OVERWRITE_NAME);
                    if (uriStr != null && !uriStr.isEmpty()) {
                        Bundle opts = new Bundle();
                        if (overwrite != null && !overwrite.trim().isEmpty()) {
                            opts.putString(HuaweiDevEvents.EXTRA_WATCHFACE_OVERWRITE_NAME, overwrite.trim());
                        }
                        sp.onInstallApp(Uri.parse(uriStr), opts);
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_P2P_SEND: {
                    HuaweiP2PCustomAppBridge bridge = sp.getHuaweiP2PCustomAppBridge();
                    String watchPkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE);
                    String watchFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_FINGERPRINT);
                    String phonePkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE);
                    String phoneFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_FINGERPRINT);
                    String requestId = intent.getStringExtra(HuaweiDevEvents.EXTRA_REQUEST_ID);
                    byte[] payload = intent.getByteArrayExtra(HuaweiDevEvents.EXTRA_DATA_BYTES);
                    if (payload == null) {
                        String text = intent.getStringExtra(HuaweiDevEvents.EXTRA_DATA);
                        payload = text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
                    }
                    bridge.sendMessage(watchPkg, watchFp, phonePkg, phoneFp, payload, requestId, null);
                    break;
                }
                case HuaweiDevEvents.CMD_P2P_PING: {
                    HuaweiP2PCustomAppBridge bridge = sp.getHuaweiP2PCustomAppBridge();
                    String watchPkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE);
                    String phonePkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE);
                    String requestId = intent.getStringExtra(HuaweiDevEvents.EXTRA_REQUEST_ID);
                    bridge.pingApp(watchPkg, phonePkg, requestId, null);
                    break;
                }
                case HuaweiDevEvents.CMD_P2P_SEND_FILE: {
                    HuaweiP2PCustomAppBridge bridge = sp.getHuaweiP2PCustomAppBridge();
                    String uriStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_URI);
                    String fileName = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_NAME);
                    String watchPkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE);
                    String watchFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_FINGERPRINT);
                    String phonePkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE);
                    String phoneFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_FINGERPRINT);
                    String requestId = intent.getStringExtra(HuaweiDevEvents.EXTRA_REQUEST_ID);
                    if (uriStr != null && !uriStr.isEmpty()) {
                        try {
                            byte[] data = readUriBytesLimited(context, Uri.parse(uriStr), 4 * 1024 * 1024, false);
                            bridge.sendFile(watchPkg, watchFp, phonePkg, phoneFp, fileName, data, requestId, null);
                        } catch (IOException e) {
                            LOG.error("Failed to read P2P send file URI", e);
                            HuaweiCustomAppRegistry.recordLog(context, deviceAddress, "OUT", "FILE", watchPkg, phonePkg, -1, "Read failed: " + e.getMessage(), 0);
                        }
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_PUSH_TILE: {
                    double lat = intent.getDoubleExtra(HuaweiDevEvents.EXTRA_TACTIX_LAT, 0.0);
                    double lon = intent.getDoubleExtra(HuaweiDevEvents.EXTRA_TACTIX_LON, 0.0);
                    int zoom = intent.getIntExtra(HuaweiDevEvents.EXTRA_TACTIX_ZOOM, TactixStore.INSTANCE.getDefaultZoom(context));
                    boolean nvg = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_NVG, false);
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> HuaweiTactixRouter.INSTANCE.pushCurrentTile(context, sp, watchPkg, null, lat, lon, zoom, nvg), "TactixTilePush").start();
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_PUSH_PACK: {
                    double lat = intent.getDoubleExtra(HuaweiDevEvents.EXTRA_TACTIX_LAT, 0.0);
                    double lon = intent.getDoubleExtra(HuaweiDevEvents.EXTRA_TACTIX_LON, 0.0);
                    int zoom = intent.getIntExtra(HuaweiDevEvents.EXTRA_TACTIX_ZOOM, TactixStore.INSTANCE.getDefaultZoom(context));
                    boolean nvg = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_NVG, false);
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> HuaweiTactixRouter.INSTANCE.pushOfflineAreaPack(context, sp, watchPkg, null, lat, lon, zoom, nvg), "TactixPackPush").start();
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_SYNC_WPS: {
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> HuaweiTactixRouter.INSTANCE.pushWaypoints(context, sp, watchPkg, null), "TactixWpsPush").start();
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_APPLY_NVG: {
                    boolean nvg = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_NVG, false);
                    int bright = intent.getIntExtra(HuaweiDevEvents.EXTRA_TACTIX_BRIGHTNESS, TactixStore.INSTANCE.getWatchNvgBrightness(context));
                    TactixOpsecController.INSTANCE.applyNvgBlackout(context, sp, nvg, bright);
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_APPLY_STEALTH: {
                    boolean stealth = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_STEALTH, false);
                    boolean disconnect = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_DISCONNECT, true);
                    TactixOpsecController.INSTANCE.applyStealthMode(context, sp, stealth, disconnect);
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_PUSH_TIMER: {
                    int sec = intent.getIntExtra(HuaweiDevEvents.EXTRA_TACTIX_TIMER_SEC, 1800);
                    boolean repeat = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_TIMER_REPEAT, true);
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> HuaweiTactixRouter.INSTANCE.pushWatchTimer(context, sp, sec, repeat, watchPkg, null), "TactixTimerPush").start();
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_PUSH_CFG: {
                    String gpsMode = intent.getStringExtra(HuaweiDevEvents.EXTRA_TACTIX_GPS_MODE);
                    if (gpsMode != null) {
                        TactixStore.INSTANCE.setWatchGpsMode(context, gpsMode);
                    }
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> HuaweiTactixRouter.INSTANCE.pushWatchConfig(context, sp, watchPkg, null), "TactixCfgPush").start();
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_KILL_SWITCH: {
                    boolean wipeWatch = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_WIPE_WATCH, true);
                    boolean wipePhone = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_WIPE_PHONE, true);
                    TactixOpsecController.INSTANCE.executeKillSwitch(context, sp, wipeWatch, wipePhone);
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_SYS_SET: {
                    String key = intent.getStringExtra(HuaweiDevEvents.EXTRA_TACTIX_SYS_KEY);
                    boolean value = intent.getBooleanExtra(HuaweiDevEvents.EXTRA_TACTIX_SYS_VALUE, false);
                    if (key != null && !key.isEmpty()) {
                        TactixOpsecController.INSTANCE.applyWatchSystemSetting(context, sp, key, value);
                    }
                    break;
                }
                case HuaweiDevEvents.CMD_TACTIX_PUSH_GPS_TIME: {
                    String watchPkg = TactixStore.getWatchBundleId(context);
                    new Thread(() -> TactixOpsecController.INSTANCE.pushPhoneGpsAndTimeSummary(context, sp, watchPkg, null), "TactixGpsPush").start();
                    break;
                }
                default:
                    break;
            }
        }
    };

    private final BroadcastReceiver huaweiP2PExternalReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!HuaweiCustomAppRegistry.isIntentApiEnabled(context)) {
                return;
            }
            String action = intent.getAction();
            if (action == null) {
                return;
            }
            String deviceAddress = intent.getStringExtra(HuaweiDevEvents.EXTRA_DEVICE_ADDRESS);
            HuaweiSupportProvider sp = findHuaweiSupportProvider(deviceAddress);
            if (sp == null) {
                LOG.warn("Ignoring external Huawei P2P intent {}: no Huawei watch connected", action);
                return;
            }
            HuaweiP2PCustomAppBridge bridge = sp.getHuaweiP2PCustomAppBridge();
            String watchPkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_PACKAGE);
            String watchFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_WATCH_FINGERPRINT);
            String phonePkg = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_PACKAGE);
            String phoneFp = intent.getStringExtra(HuaweiDevEvents.EXTRA_PHONE_FINGERPRINT);
            String requestId = intent.getStringExtra(HuaweiDevEvents.EXTRA_REQUEST_ID);

            if (HuaweiDevEvents.ACTION_EXT_P2P_SEND.equals(action)) {
                byte[] payload = intent.getByteArrayExtra(HuaweiDevEvents.EXTRA_DATA_BYTES);
                if (payload == null) {
                    String text = intent.getStringExtra(HuaweiDevEvents.EXTRA_DATA);
                    payload = text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
                }
                bridge.sendMessage(watchPkg, watchFp, phonePkg, phoneFp, payload, requestId, null);
            } else if (HuaweiDevEvents.ACTION_EXT_P2P_PING.equals(action)) {
                bridge.pingApp(watchPkg, phonePkg, requestId, null);
            } else if (HuaweiDevEvents.ACTION_EXT_P2P_SEND_FILE.equals(action)) {
                String fileName = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_NAME);
                byte[] data = intent.getByteArrayExtra(HuaweiDevEvents.EXTRA_DATA_BYTES);
                String uriStr = intent.getStringExtra(HuaweiDevEvents.EXTRA_FILE_URI);
                if (data == null && uriStr != null && !uriStr.isEmpty()) {
                    try {
                        data = readUriBytesLimited(context, Uri.parse(uriStr), 4 * 1024 * 1024, true);
                    } catch (IOException e) {
                        LOG.warn("Rejected external P2P file URI: {}", e.getMessage());
                        return;
                    }
                }
                if (data != null) {
                    bridge.sendFile(watchPkg, watchFp, phonePkg, phoneFp, fileName, data, requestId, null);
                }
            }
        }
    };

    private static byte[] readUriBytesLimited(Context context, Uri uri, int maxBytes, boolean blockPrivateDataDir) throws IOException {
        if (blockPrivateDataDir && "file".equalsIgnoreCase(uri.getScheme())) {
            String path = uri.getPath();
            if (path == null) {
                throw new IOException("Invalid file URI");
            }
            String canonical = new File(path).getCanonicalPath();
            String dataDir = new File(context.getApplicationInfo().dataDir).getCanonicalPath();
            if (canonical.startsWith(dataDir)) {
                throw new IOException("Refusing access to private app data directory");
            }
        }
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) {
                throw new IOException("Cannot open URI stream");
            }
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("File exceeds " + maxBytes + " bytes limit");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private void refreshHuaweiLocalServer() {
        int port = HuaweiCustomAppRegistry.getLocalServerPort(this);
        if (!HuaweiPlayBridge.isNetworkSupported()) {
            HuaweiDevEvents.emitLocalServerStatus(this, false, port, "Available in Play flavor only");
            return;
        }
        if (HuaweiCustomAppRegistry.isLocalServerEnabled(this)) {
            String token = HuaweiCustomAppRegistry.getOrCreateLocalServerToken(this);
            boolean ok = HuaweiPlayBridge.startLocalServer(port, token, huaweiLocalBridgeDelegate);
            HuaweiDevEvents.emitLocalServerStatus(this, ok, port,
                    ok ? "Listening on 127.0.0.1:" + port : "Failed to bind 127.0.0.1:" + port);
        } else {
            HuaweiPlayBridge.stopLocalServer();
            HuaweiDevEvents.emitLocalServerStatus(this, false, port, "Stopped");
        }
    }

    private final HuaweiLocalBridgeDelegate huaweiLocalBridgeDelegate = new HuaweiLocalBridgeDelegate() {
        @NonNull
        @Override
        public String getStatusJson() {
            JSONObject obj = new JSONObject();
            try {
                HuaweiSupportProvider sp = findHuaweiSupportProvider(null);
                boolean connected = sp != null && sp.getDevice() != null && sp.getDevice().isInitialized();
                obj.put("connected", connected);
                obj.put("serverPort", HuaweiCustomAppRegistry.getLocalServerPort(DeviceCommunicationService.this));
                obj.put("phonePackage", HuaweiCustomAppRegistry.getDefaultPhonePackage(DeviceCommunicationService.this));
                obj.put("phoneFingerprint", HuaweiCustomAppRegistry.getDefaultPhoneFingerprint(DeviceCommunicationService.this));
                if (sp != null) {
                    GBDevice dev = sp.getDevice();
                    HuaweiState state = sp.getDeviceState();
                    obj.put("deviceAddress", dev != null ? dev.getAddress() : "");
                    obj.put("deviceName", dev != null ? dev.getName() : "");
                    obj.put("productModel", state.getProductModel());
                    obj.put("softwareVersion", state.getSoftwareVersion());
                    obj.put("serialNumber", state.getSerialNumber());
                    obj.put("negotiationMac", state.getNegotiationMac());
                    obj.put("securityUdid", state.getSecurityUdid());
                    obj.put("developerUdid", state.getDeveloperUdid());
                    obj.put("devAssistRegistered", sp.getHuaweiP2PDevAssistApp() != null);
                }
                JSONArray apps = new JSONArray();
                for (HuaweiCustomAppRegistry.CustomWatchApp app : HuaweiCustomAppRegistry.getApps(DeviceCommunicationService.this)) {
                    apps.put(app.toJson());
                }
                obj.put("registeredApps", apps);
            } catch (Exception ignored) {
            }
            return obj.toString();
        }

        @NonNull
        @Override
        public String getMessagesJson(long sinceId) {
            JSONObject obj = new JSONObject();
            try {
                JSONArray arr = new JSONArray();
                for (HuaweiCustomAppRegistry.P2PLogEntry entry : HuaweiCustomAppRegistry.getLogs(sinceId)) {
                    arr.put(entry.toJson());
                }
                obj.put("messages", arr);
            } catch (Exception ignored) {
            }
            return obj.toString();
        }

        @Override
        public void sendP2PMessage(
                @NonNull String watchPackage,
                @Nullable String watchFingerprint,
                @Nullable String phonePackage,
                @Nullable String phoneFingerprint,
                @NonNull byte[] payload,
                @Nullable String requestId,
                @NonNull Function3<? super Boolean, ? super Integer, ? super String, Unit> callback
        ) {
            HuaweiSupportProvider sp = findHuaweiSupportProvider(null);
            if (sp == null) {
                callback.invoke(false, -1, "No connected Huawei watch");
                return;
            }
            sp.getHuaweiP2PCustomAppBridge().sendMessage(
                    watchPackage, watchFingerprint, phonePackage, phoneFingerprint, payload, requestId,
                    callback::invoke
            );
        }

        @Override
        public void pingP2PApp(
                @NonNull String watchPackage,
                @Nullable String phonePackage,
                @Nullable String requestId,
                @NonNull Function3<? super Boolean, ? super Integer, ? super String, Unit> callback
        ) {
            HuaweiSupportProvider sp = findHuaweiSupportProvider(null);
            if (sp == null) {
                callback.invoke(false, -1, "No connected Huawei watch");
                return;
            }
            sp.getHuaweiP2PCustomAppBridge().pingApp(watchPackage, phonePackage, requestId, callback::invoke);
        }

        @Override
        public void sendP2PFile(
                @NonNull String watchPackage,
                @Nullable String watchFingerprint,
                @Nullable String phonePackage,
                @Nullable String phoneFingerprint,
                @NonNull String fileName,
                @NonNull byte[] data,
                @Nullable String requestId,
                @NonNull Function3<? super Boolean, ? super Integer, ? super String, Unit> callback
        ) {
            HuaweiSupportProvider sp = findHuaweiSupportProvider(null);
            if (sp == null) {
                callback.invoke(false, -1, "No connected Huawei watch");
                return;
            }
            sp.getHuaweiP2PCustomAppBridge().sendFile(
                    watchPackage, watchFingerprint, phonePackage, phoneFingerprint, fileName, data, requestId,
                    callback::invoke
            );
        }

        @Override
        public void installBinApp(
                @NonNull byte[] data,
                @NonNull String method,
                @NonNull Function3<? super Boolean, ? super Integer, ? super String, Unit> callback
        ) {
            HuaweiSupportProvider sp = findHuaweiSupportProvider(null);
            if (sp == null) {
                callback.invoke(false, -1, "No connected Huawei watch");
                return;
            }
            if ("devassist".equalsIgnoreCase(method)) {
                HuaweiP2PDevAssistApp devAssist = sp.getHuaweiP2PDevAssistApp();
                if (devAssist == null) {
                    callback.invoke(false, -1, "DevEco P2P service is not registered");
                    return;
                }
                devAssist.installDevAppBytes(data, null);
                callback.invoke(true, 0, "Queued DevEco P2P install");
                return;
            }
            try {
                File tmp = new File(getCacheDir(), "huawei_http_install_" + System.currentTimeMillis() + ".bin");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(data);
                }
                sp.onInstallApp(Uri.fromFile(tmp), new Bundle());
                callback.invoke(true, 0, "Queued standard 0x28 install");
            } catch (IOException e) {
                callback.invoke(false, -1, "Failed to stage .bin: " + e.getMessage());
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (key == null) return;

        switch (key) {
            case GBPrefs.DEVICE_AUTO_RECONNECT -> {
                for (DeviceStruct deviceStruct : deviceStructs) {
                    boolean autoReconnect = getPrefs().getAutoReconnect(deviceStruct.getDevice());
                    deviceStruct.getDeviceSupport().setAutoReconnect(autoReconnect);
                }
            }
            case GBPrefs.CHART_MAX_HEART_RATE, GBPrefs.CHART_MIN_HEART_RATE ->
                    HeartRateUtils.getInstance().updateCachedHeartRatePreferences();
            case GBPrefs.PREF_ALLOW_INTENT_API -> {
                allowBluetoothIntentApi = sharedPreferences.getBoolean(GBPrefs.PREF_ALLOW_INTENT_API, false);
                LOG.info("allowBluetoothIntentApi changed to {}", allowBluetoothIntentApi);
            }
            case GBPrefs.NAVIGATION_ALLOW_UNSUPPORTED_DEVICES -> updateReceiversState();
        }

        deviceReceiversManager.onSharedPreferenceChanged(sharedPreferences, key);
    }

    protected boolean hasPrefs() {
        return getPrefs().getPreferences() != null;
    }

    public GBPrefs getPrefs() {
        return GBApplication.getPrefs();
    }

    public GBDevice[] getGBDevices() {
        GBDevice[] devices = new GBDevice[deviceStructs.size()];
        for (int i = 0; i < devices.length; i++) {
            devices[i] = deviceStructs.get(i).getDevice();
        }
        return devices;
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    public void onTimeout(int startId) {
        LOG.info("onTimeout startId={}", startId);
        super.onTimeout(startId);
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public void onTimeout(int startId, int fgsType) {
        LOG.info("onTimeout startId={} fgsType={}", startId, fgsType);
        super.onTimeout(startId, fgsType);
    }

    private static void stressTestDispose(DeviceSupport deviceSupport) {
        SharedPreferences pref = GBApplication.getDeviceSpecificSharedPrefs(deviceSupport.getDevice().getAddress());
        final boolean extra = pref.getBoolean(PREF_DEVICE_STRESS_TEST_DISPOSE, false);

        LOG.debug("stress test - dispose(normal)");
        deviceSupport.dispose();
        if (extra) {
            LOG.debug("stress test - dispose(extra)");
            deviceSupport.dispose();
        }
    }

    private static boolean stressTestConnect(DeviceSupport deviceSupport) {
        SharedPreferences pref = GBApplication.getDeviceSpecificSharedPrefs(deviceSupport.getDevice().getAddress());

        final int extras = pref.getInt(PREF_DEVICE_STRESS_TEST_CONNECT_COUNT, 0);
        final boolean parallel = pref.getBoolean(PREF_DEVICE_STRESS_TEST_CONNECT_PARALLEL, false);

        LOG.debug("stress test - connect() extras:{} parallel:{}", extras, parallel);

        StressTestConnect[] testers = new StressTestConnect[extras + 1];
        for (int i = 0; i < testers.length; i++) {
            testers[i] = new StressTestConnect(i, deviceSupport);
        }

        if (parallel) {
            // parallel calls
            for (int i = 0; i < testers.length; i++) {
                testers[i].start();
            }
            for (int i = testers.length - 1; 0 <= i; i--) {
                // reverse order to increase chances that something "interesting" happens
                try {
                    testers[i].join(0L);
                } catch (final Throwable t) {
                    LOG.debug("stress test - connect(#{}) join exception", i, t);
                }
            }
            LOG.debug("stress test - connect() parallel => {}", testers[0].result);
            return testers[0].result;
        } else {
            // serial calls
            for (int i = 0; i < testers.length; i++) {
                testers[i].run();
            }
            LOG.debug("stress test - connect() serial => {}", testers[0].result);
            return testers[0].result;
        }
    }

    private static class StressTestConnect extends Thread {
        private final int i;
        private final DeviceSupport support;
        boolean result;

        StressTestConnect(int index, DeviceSupport deviceSupport) {
            i = index;
            support = deviceSupport;
        }

        @Override
        public void run() {
            LOG.debug("stress test - connect(#{})", i);
            try {
                result = support.connect();
                LOG.debug("stress test - connect(#{}) => {}", i, result);
            } catch (Throwable t) {
                LOG.error("stress test - connect(#{}) exception", i, t);
            }
        }
    }
}
