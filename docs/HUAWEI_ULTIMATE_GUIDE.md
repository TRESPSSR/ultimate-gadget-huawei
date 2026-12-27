# Huawei Watch GT 5 Pro Developer & P2P Guide

This fork extends `UltimateGadget` with full Huawei Lite Wearable developer workflows — sideloading signed `.bin` apps, DevEco Assistant P2P installs, HarmonyOS 6+ watchface overwrite, self-hosted JSON app catalogs, and a universal Wear Engine (`0x34`) P2P bridge — without requiring Huawei Health.

## 1. Pairing & Capturing UDIDs

1. Pair your Huawei Watch GT 5 Pro in **UltimateGadget** normally.
2. Open the device screen and tap **Huawei Dev & P2P Studio** (or the developer icon inside **Watch apps**).
3. Under the **Identity** tab, verify both identifiers:
   - **Security UDID (`0x01/0x33`)**: reported by the watch during security negotiation (`tag 0x05`).
   - **Developer UDID**: `SHA-256(serialNumber + macWithoutColons)` in uppercase hex (using the negotiation MAC `tag 0x09` when present, falling back to the Bluetooth MAC).

> **Important (HarmonyOS 5/6+ / GT 5 Pro):** When the two UDIDs differ, the watch displays a mismatch warning. Put the **Developer UDID** in your debug `.p7b` signing profile's `debug-info.device-ids` list.

## 2. Building & Signing Lite Wearable `.bin` Apps

Huawei Watch GT 5 Pro runs **Lite Wearable** apps (JS/HML/CSS on JerryScript, OpenHarmony API 9 SDK + Node 16 -> signed `.bin`), **not** ArkTS `.hap` packages.

Key rules:
- Use `requireModule('@system.wearengine')` (do **not** use ES `import` for system modules).
- Omit `supportLists` from `config.json`.
- Open a brief splash screen (`pages/index/index`) and switch via `router.replace({ uri: 'pages/main/main' })` before registering the Wear Engine receiver.
- Keep `icon_small.png`/`icon_small.bin` inside the package so validation passes.
- Keep P2P JSON payloads at or under **1000 UTF-8 bytes** (use file transfer for larger blobs).

A starter template lives in `watch-sdk/sample-app/` and shares `watch-sdk/common/bridge.js`.

Validate any `.bin` before installing:

```bash
python3 watch-sdk/tools/check-watch-bin.py path/to/app.bin --udid YOUR_DEVELOPER_UDID
```

## 3. Installing, Updating & Error 103 Triage

Open **Install** in **Huawei Dev & P2P Studio**:

- **Local `.bin` Pre-Flight:** inspects app name, package, version/code, vendor, profile type, `icon_small`, signature trailer, Wear Engine fingerprint, and UDID match against the connected watch.
- **Install Standard (`0x28`):** uploads through Huawei's standard app channel. Automatically appends `_UPDATE` when the package is already installed.
- **Install DevEco P2P:** uploads `entry.bin` over `com.huawei.deveco.assistant` <-> `in.huawei.bundlems` (upload type `7`) and triggers installation.
- **Error 103 hints:**
  - **At `< 50%`:** signature/profile check failure — verify Developer UDID, `bundleName`, and debug `.p7b` profile.
  - **At `>= 50%`:** package validation failure — bump `version.code`, confirm `icon_small` exists, or uninstall a conflicting cert build first.
- **HarmonyOS 6+ Watchface Overwrite:** pick an existing user watchface slot and choose a `.hwt` file to overwrite it in place.
- **Uninstall:** remove by package name using either Standard (`0x2A`) or DevEco P2P.

## 4. Custom JSON App Store

Create an `index.json` catalog:

```json
{
  "apps": [
    {
      "package": "com.example.ultimatesample",
      "name": "Ultimate P2P Sample",
      "versionName": "1.0.0",
      "versionCode": 1000000,
      "size": 123456,
      "sha256": "0123456789abcdef...",
      "description": "Sample Lite Wearable P2P app",
      "download": "apps/sample.bin"
    }
  ]
}
```

- **Mainline flavor** (no `INTERNET` permission): supports `file://` and `content://` catalogs.
- **Play flavor**: also supports `http://` and `https://` catalogs with SHA-256 verification before pre-flight.

## 5. Watch-to-Phone P2P Communication

### Phone Identity
The default phone fingerprint matches HuaSideload's `bridge.js` for drop-in watch-app compatibility. Copy the exact constants from the **Identity** tab into `watch-sdk/common/bridge.js`.

### Option A: Opt-in External Android Intent API
Disabled by default. Toggle **Enable external Intent API** under **Identity**. Receivers are registered dynamically (no exported manifest receiver).

Send a message from `adb`/Termux/Tasker:

```bash
adb shell am broadcast \
  -a nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_SEND \
  --es watch_package com.example.ultimatesample \
  --es data '{"cmd":"hello"}'
```

Outgoing actions:
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_SEND`
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_PING`
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_SEND_FILE` (`file://` inside private app data is rejected)

Incoming broadcasts (emitted only when enabled):
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_MESSAGE`
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_ACK`
- `nodomain.freeyourgadget.gadgetbridge.HUAWEI_P2P_FILE`

### Option B: Loopback HTTP / SSE Bridge (Play flavor only)
Binds strictly to `127.0.0.1` (default port `18421`) with constant-time Bearer authentication and no wildcard CORS.

```bash
export BRIDGE_TOKEN="<YOUR_BRIDGE_TOKEN>"
curl -H "Authorization: Bearer $BRIDGE_TOKEN" http://127.0.0.1:18421/v1/status
python3 watch-sdk/tools/phone-bridge-demo.py events
python3 watch-sdk/tools/phone-bridge-demo.py send com.example.ultimatesample '{"cmd":"hi"}'
python3 watch-sdk/tools/phone-bridge-demo.py install app.bin --method devassist
```

Endpoints:
- `GET /v1/status`
- `GET /v1/messages?since=<id>`
- `GET /v1/events` (SSE)
- `POST /v1/p2p/send`
- `POST /v1/p2p/ping`
- `POST /v1/p2p/file`
- `POST /v1/apps/install?method=standard|devassist`

## 6. Tactix & AlpineQuest Suite + Headless CLI Signing

Open **Tactix & AlpineQuest** on the watch screen inside UltimateGadget to sync custom offline AlpineQuest `.aqm` (`FLATPACK1`), `.mbtiles`, or `.sqlitedb` raster tiles, GPX/KML waypoints, and tracks to the standalone `watch-sdk/tactix-suite/` Lite Wearable app.

- **Headless builds (no DevEco Studio needed):** `.github/workflows/watch-app.yml` compiles `tactix-suite` and `sample-app` with OpenHarmony API 9 (`ace-loader` + `restool` + `haptobin_tool.jar`) and uploads `watch-bins` + `hap-sign-tool.jar`.
- **One-time signing kit (kept outside git under `~/.huawei-signing/`):**
  ```bash
  bash watch-sdk/tools/init-watch-signing.sh
  ```
- **Local `-inForm bin` signing + wireless install:**
  ```bash
  bash watch-sdk/tools/sign-watch-bin.sh dist-watch/tactix-suite-unsigned.bin --install
  ```
- **AlpineQuest interop:** Waypoints and watch-recorded GPX tracks launch straight into `psyberia.alpinequest.full` via `net.psyberia.intent.action.DISPLAY_LOCATION` / `ACTION_VIEW` GPX intents.
