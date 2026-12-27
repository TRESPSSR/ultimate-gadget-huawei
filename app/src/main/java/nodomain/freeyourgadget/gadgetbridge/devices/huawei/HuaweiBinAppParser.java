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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class HuaweiBinAppParser {
    private static final Logger LOG = LoggerFactory.getLogger(HuaweiBinAppParser.class);

    public static class HuaweiBinAppParseError extends Exception {
        public HuaweiBinAppParseError(String str) {
            super(str);
        }
    }

    public static class AppFileEntry {
        public String filename;
        public String path;
        public byte[] content;
    }

    private static final byte BIN_APP_MAGIC = (byte) 0xbe;

    private static final int SIGN_HEADER_LEN = 32;
    private static final int MAX_PROFILE_TAIL_BYTES = 64 * 1024;
    private static final byte[] SIGN_MAGIC = "hw signed app   ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SIGN_VERSION = "1000".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PROFILE_MARKER = "{\"version-name\"".getBytes(StandardCharsets.US_ASCII);

    private static final char[] BASE64_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] BASE64_DECODE = buildBase64DecodeTable();

    private String packageName;
    private String appName;
    private String versionName;
    private int versionCode;
    private String vendor;
    private String profileType = "unknown";
    private final ArrayList<String> allowedUdids = new ArrayList<>();
    private String developerPublicKeyBase64;
    private String wearEngineFingerprint;
    private boolean hasSmallIcon;
    private boolean hasSignatureTrailer;
    private final ArrayList<AppFileEntry> entries = new ArrayList<>();

    public String getPackageName() {
        return packageName;
    }

    public String getAppName() {
        return appName;
    }

    public String getVersionName() {
        return versionName;
    }

    public int getVersionCode() {
        return versionCode;
    }

    public String getVendor() {
        return vendor;
    }

    public String getProfileType() {
        return profileType;
    }

    public List<String> getAllowedUdids() {
        return Collections.unmodifiableList(allowedUdids);
    }

    public String getDeveloperPublicKeyBase64() {
        return developerPublicKeyBase64;
    }

    public String getWearEngineFingerprint() {
        return wearEngineFingerprint;
    }

    public boolean hasSmallIcon() {
        return hasSmallIcon;
    }

    public boolean hasSignatureTrailer() {
        return hasSignatureTrailer;
    }

    public boolean isUdidAllowed(String udid) {
        if (udid == null || udid.trim().isEmpty()) {
            return false;
        }
        String needle = udid.trim().toUpperCase(Locale.ROOT);
        for (String allowed : allowedUdids) {
            if (allowed != null && allowed.trim().toUpperCase(Locale.ROOT).equals(needle)) {
                return true;
            }
        }
        return false;
    }

    public List<AppFileEntry> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    public byte[] getEntryContent(String filename) {
        for (AppFileEntry en : entries) {
            if (en.filename.equals(filename)) {
                return en.content;
            }
        }
        return null;
    }

    private byte[] readData(ByteBuffer data) throws Exception {
        if (data.remaining() < 8) {
            throw new HuaweiBinAppParseError("Truncated data length");
        }
        long len = data.getLong();
        if (len > Integer.MAX_VALUE || len <= 0 || len > data.remaining()) {
            throw new HuaweiBinAppParseError("Invalid data length");
        }
        byte[] newPayload = new byte[(int) len];
        data.get(newPayload, 0, (int) len);
        return newPayload;
    }

    private String readStringInternal(ByteBuffer data, int len) {
        byte[] newPayload = new byte[len];
        data.get(newPayload, 0, len);
        return new String(newPayload, StandardCharsets.UTF_8);
    }


    private String readString(ByteBuffer data) throws Exception {
        if (data.remaining() < 4) {
            throw new HuaweiBinAppParseError("Truncated string length");
        }
        int len = data.getInt();
        if (len <= 0 || len > data.remaining()) {
            throw new HuaweiBinAppParseError("Invalid string length");
        }
        return readStringInternal(data, len);
    }

    private String readEmptyString(ByteBuffer data) throws Exception {
        if (data.remaining() < 4) {
            throw new HuaweiBinAppParseError("Truncated string length");
        }
        int len = data.getInt();
        if (len < 0 || len > data.remaining()) {
            throw new HuaweiBinAppParseError("Invalid string length");
        }
        return readStringInternal(data, len);
    }

    private int getSignLen(byte[] in) {
        if (in == null || in.length < SIGN_HEADER_LEN) {
            return 0;
        }
        byte[] signatureHeader = Arrays.copyOfRange(in, in.length - SIGN_HEADER_LEN, in.length);
        ByteBuffer signatureHeaderBuf = ByteBuffer.wrap(signatureHeader);
        byte[] magic = new byte[SIGN_MAGIC.length];
        signatureHeaderBuf.get(magic, 0, SIGN_MAGIC.length);
        if (!Arrays.equals(SIGN_MAGIC, magic))
            return 0;
        byte[] version = new byte[SIGN_VERSION.length];
        signatureHeaderBuf.get(version, 0, SIGN_VERSION.length);
        if (!Arrays.equals(SIGN_VERSION, version))
            return 0;
        int len = signatureHeaderBuf.getInt();
        if (len <= 0 || len > in.length) {
            return 0;
        }
        this.hasSignatureTrailer = true;
        //NOTE: we need only signature size.
        return len;
    }

    public void parseData(byte[] in) throws Exception {
        if (in == null || in.length < 1) {
            throw new HuaweiBinAppParseError("Empty app binary");
        }
        this.entries.clear();
        this.allowedUdids.clear();
        this.hasSignatureTrailer = false;
        this.hasSmallIcon = false;
        this.profileType = "unknown";
        this.developerPublicKeyBase64 = null;
        this.wearEngineFingerprint = null;
        this.appName = null;
        this.versionName = null;
        this.versionCode = 0;
        this.vendor = null;

        //NOTE: Binary app file signed. We should avoid to read this signature.
        int signLen = getSignLen(in);
        ByteBuffer data = ByteBuffer.wrap(in);

        byte magic = data.get();
        if (magic != BIN_APP_MAGIC) {
            throw new HuaweiBinAppParseError("Invalid magic");
        }
        this.packageName = readString(data);
        while (data.remaining() > signLen) {
            AppFileEntry ent = new AppFileEntry();
            ent.filename = readString(data);
            ent.path = readEmptyString(data);
            ent.content = readData(data);
            if ("icon_small.bin".equals(ent.filename) || "icon_small.png".equals(ent.filename)) {
                this.hasSmallIcon = true;
            }
            entries.add(ent);
        }

        parseConfigMetadata();
        parseProfileMetadata(in);
    }

    private void parseConfigMetadata() {
        try {
            byte[] configBytes = getEntryContent("config.json");
            if (configBytes != null) {
                JSONObject root = new JSONObject(new String(configBytes, StandardCharsets.UTF_8));
                JSONObject app = root.optJSONObject("app");
                if (app != null) {
                    if (this.packageName == null || this.packageName.isEmpty()) {
                        this.packageName = app.optString("bundleName", null);
                    }
                    this.vendor = optNonEmpty(app, "vendor");
                    JSONObject version = app.optJSONObject("version");
                    if (version != null) {
                        this.versionName = optNonEmpty(version, "name");
                        this.versionCode = version.optInt("code", 0);
                    }
                }
                JSONObject module = root.optJSONObject("module");
                if (module != null) {
                    JSONArray abilities = module.optJSONArray("abilities");
                    if (abilities != null && abilities.length() > 0) {
                        JSONObject first = abilities.optJSONObject(0);
                        if (first != null) {
                            String label = first.optString("label", "").trim();
                            if (!label.isEmpty() && !label.startsWith("$string:")) {
                                this.appName = label;
                            }
                        }
                    }
                }
            }
            if (this.appName == null || this.appName.isEmpty()) {
                byte[] stringsBytes = getEntryContent("string.json");
                if (stringsBytes != null) {
                    JSONObject stringsRoot = new JSONObject(new String(stringsBytes, StandardCharsets.UTF_8));
                    JSONArray stringArr = stringsRoot.optJSONArray("string");
                    if (stringArr != null) {
                        for (int i = 0; i < stringArr.length(); i++) {
                            JSONObject item = stringArr.optJSONObject(i);
                            if (item != null && "app_name".equals(item.optString("name"))) {
                                String val = optNonEmpty(item, "value");
                                if (val != null) {
                                    this.appName = val;
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            if (this.appName == null || this.appName.isEmpty()) {
                this.appName = this.packageName;
            }
        } catch (Exception e) {
            LOG.warn("Could not parse config.json metadata for {}: {}", this.packageName, e.getMessage());
        }
    }

    private void parseProfileMetadata(byte[] rawData) {
        try {
            int tailLen = Math.min(rawData.length, MAX_PROFILE_TAIL_BYTES);
            int tailStart = rawData.length - tailLen;
            int markerIdx = indexOf(rawData, PROFILE_MARKER, tailStart);
            if (markerIdx < 0) {
                return;
            }
            int endIdx = findBalancedJsonEnd(rawData, markerIdx);
            if (endIdx <= markerIdx) {
                return;
            }
            String jsonStr = new String(rawData, markerIdx, endIdx - markerIdx, StandardCharsets.UTF_8);
            JSONObject profile = new JSONObject(jsonStr);

            String type = optNonEmpty(profile, "type");
            if (type != null) {
                this.profileType = type;
            }

            JSONObject debugInfo = profile.optJSONObject("debug-info");
            if (debugInfo != null) {
                JSONArray deviceIds = debugInfo.optJSONArray("device-ids");
                if (deviceIds != null) {
                    for (int i = 0; i < deviceIds.length(); i++) {
                        String id = deviceIds.optString(i, "").trim();
                        if (!id.isEmpty()) {
                            this.allowedUdids.add(id);
                        }
                    }
                }
            }

            JSONObject bundleInfo = profile.optJSONObject("bundle-info");
            if (bundleInfo != null) {
                if (this.packageName == null || this.packageName.isEmpty()) {
                    this.packageName = optNonEmpty(bundleInfo, "bundle-name");
                }
                String pem = optNonEmpty(bundleInfo, "development-certificate");
                if (pem == null) {
                    pem = optNonEmpty(bundleInfo, "distribution-certificate");
                }
                if (pem != null) {
                    String pubKeyB64 = extractUncompressedEcPublicKeyBase64(pem);
                    if (pubKeyB64 != null) {
                        this.developerPublicKeyBase64 = pubKeyB64;
                        if (this.packageName != null && !this.packageName.isEmpty()) {
                            this.wearEngineFingerprint = this.packageName + "_" + pubKeyB64;
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOG.warn("Could not parse signing profile metadata for {}: {}", this.packageName, e.getMessage());
        }
    }

    /**
     * Extracts the uncompressed EC public key point (0x04 || X || Y) from a PEM-encoded X.509
     * certificate and encodes it with standard Base64 (no line wraps), matching Huawei Wear
     * Engine's {@code appverify GetAppid} format ({@code packageName + "_" + base64(pubkey)}).
     */
    public static String extractUncompressedEcPublicKeyBase64(String pem) {
        try {
            StringBuilder body = new StringBuilder();
            String[] lines = pem.replace("\r", "").split("\n");
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("-----")) {
                    continue;
                }
                body.append(trimmed);
            }
            if (body.length() == 0) {
                return null;
            }
            byte[] der = base64Decode(body.toString());
            if (der == null || der.length == 0) {
                return null;
            }
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Certificate cert = cf.generateCertificate(new ByteArrayInputStream(der));
            if (!(cert.getPublicKey() instanceof ECPublicKey)) {
                return null;
            }
            ECPublicKey ecPub = (ECPublicKey) cert.getPublicKey();
            ECPoint point = ecPub.getW();
            int fieldLen = (ecPub.getParams().getCurve().getField().getFieldSize() + 7) / 8;
            byte[] x = toFixedUnsignedBytes(point.getAffineX(), fieldLen);
            byte[] y = toFixedUnsignedBytes(point.getAffineY(), fieldLen);
            byte[] uncompressed = new byte[1 + fieldLen + fieldLen];
            uncompressed[0] = 0x04;
            System.arraycopy(x, 0, uncompressed, 1, fieldLen);
            System.arraycopy(y, 0, uncompressed, 1 + fieldLen, fieldLen);
            return base64Encode(uncompressed);
        } catch (Exception e) {
            LOG.warn("Failed to extract EC public key from certificate: {}", e.getMessage());
            return null;
        }
    }

    private static byte[] toFixedUnsignedBytes(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[length];
        if (raw.length == length) {
            return raw;
        }
        if (raw.length > length) {
            // Strip leading sign byte(s)
            System.arraycopy(raw, raw.length - length, out, 0, length);
        } else {
            // Left-pad with zeroes
            System.arraycopy(raw, 0, out, length - raw.length, raw.length);
        }
        return out;
    }

    private static String optNonEmpty(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) {
            return null;
        }
        String value = obj.optString(key, "").trim();
        return value.isEmpty() ? null : value;
    }

    private static int indexOf(byte[] haystack, byte[] needle, int fromIndex) {
        int limit = haystack.length - needle.length;
        for (int i = Math.max(0, fromIndex); i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return i;
            }
        }
        return -1;
    }

    private static int findBalancedJsonEnd(byte[] data, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < data.length; i++) {
            byte b = data[i];
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (b == '\\') {
                    escaped = true;
                } else if (b == '"') {
                    inString = false;
                }
                continue;
            }
            if (b == '"') {
                inString = true;
            } else if (b == '{') {
                depth++;
            } else if (b == '}') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static int[] buildBase64DecodeTable() {
        int[] table = new int[128];
        Arrays.fill(table, -1);
        for (int i = 0; i < BASE64_ALPHABET.length; i++) {
            table[BASE64_ALPHABET[i]] = i;
        }
        return table;
    }

    static String base64Encode(byte[] input) {
        StringBuilder out = new StringBuilder(((input.length + 2) / 3) * 4);
        int i = 0;
        while (i < input.length) {
            int b0 = input[i++] & 0xFF;
            int b1 = i < input.length ? input[i++] & 0xFF : -1;
            int b2 = i < input.length ? input[i++] & 0xFF : -1;
            out.append(BASE64_ALPHABET[b0 >>> 2]);
            out.append(BASE64_ALPHABET[((b0 & 0x03) << 4) | (b1 >= 0 ? (b1 >>> 4) : 0)]);
            out.append(b1 >= 0 ? BASE64_ALPHABET[((b1 & 0x0F) << 2) | (b2 >= 0 ? (b2 >>> 6) : 0)] : '=');
            out.append(b2 >= 0 ? BASE64_ALPHABET[b2 & 0x3F] : '=');
        }
        return out.toString();
    }

    static byte[] base64Decode(String input) {
        if (input == null) {
            return null;
        }
        int len = input.length();
        byte[] tmp = new byte[(len * 3) / 4 + 3];
        int outPos = 0;
        int acc = 0;
        int bits = 0;
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (c == '=' || c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                continue;
            }
            if (c >= 128) {
                return null;
            }
            int v = BASE64_DECODE[c];
            if (v < 0) {
                return null;
            }
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                tmp[outPos++] = (byte) ((acc >>> bits) & 0xFF);
            }
        }
        return Arrays.copyOf(tmp, outPos);
    }
}
