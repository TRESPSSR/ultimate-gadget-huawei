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
package nodomain.freeyourgadget.gadgetbridge.devices.huawei;

import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECPoint;

public class HuaweiBinAppParserProfileTest {

    private static final String TEST_UDID = "AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899";

    @Test
    public void testParsesMetadataProfileAndWearEngineFingerprint() throws Exception {
        // Generate an ephemeral EC P-256 keypair and minimal self-signed DER X.509 cert at runtime.
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();
        byte[] certDer = buildSelfSignedX509V1(kp);
        String pem = toPem(certDer, "CERTIFICATE");

        String pkg = "com.example.ultimatesample";
        String configJson = "{"
                + "\"app\":{\"bundleName\":\"" + pkg + "\",\"vendor\":\"demo\",\"version\":{\"name\":\"1.2.3\",\"code\":10203}},"
                + "\"module\":{\"abilities\":[{\"label\":\"$string:app_name\"}]}"
                + "}";
        String stringJson = "{\"string\":[{\"name\":\"app_name\",\"value\":\"Sample App\"}]}";
        String profileJson = "{"
                + "\"version-name\":\"1.0.0\","
                + "\"type\":\"debug\","
                + "\"debug-info\":{\"device-ids\":[\"" + TEST_UDID + "\"]},"
                + "\"bundle-info\":{\"bundle-name\":\"" + pkg + "\",\"development-certificate\":\"" + pem.replace("\n", "\\n") + "\"}"
                + "}";

        byte[] bin = buildSyntheticBin(pkg, configJson, stringJson, profileJson);

        HuaweiBinAppParser parser = new HuaweiBinAppParser();
        parser.parseData(bin);

        Assert.assertEquals(pkg, parser.getPackageName());
        Assert.assertEquals("Sample App", parser.getAppName());
        Assert.assertEquals("1.2.3", parser.getVersionName());
        Assert.assertEquals(10203, parser.getVersionCode());
        Assert.assertEquals("demo", parser.getVendor());
        Assert.assertEquals("debug", parser.getProfileType());
        Assert.assertTrue(parser.hasSmallIcon());
        Assert.assertTrue(parser.hasSignatureTrailer());
        Assert.assertTrue(parser.isUdidAllowed(TEST_UDID));
        Assert.assertTrue(parser.isUdidAllowed(TEST_UDID.toLowerCase()));
        Assert.assertFalse(parser.isUdidAllowed("0000"));

        ECPublicKey ecPub = (ECPublicKey) kp.getPublic();
        ECPoint pt = ecPub.getW();
        byte[] uncompressed = new byte[65];
        uncompressed[0] = 0x04;
        copyFixed(pt.getAffineX(), uncompressed, 1, 32);
        copyFixed(pt.getAffineY(), uncompressed, 33, 32);
        String expectedB64 = HuaweiBinAppParser.base64Encode(uncompressed);

        Assert.assertEquals(expectedB64, parser.getDeveloperPublicKeyBase64());
        Assert.assertEquals(pkg + "_" + expectedB64, parser.getWearEngineFingerprint());
    }

    @Test
    public void testBase64RoundTrip() {
        byte[] raw = "Huawei GT 5 Pro Wear Engine!".getBytes(StandardCharsets.UTF_8);
        String encoded = HuaweiBinAppParser.base64Encode(raw);
        Assert.assertArrayEquals(raw, HuaweiBinAppParser.base64Decode(encoded));
    }

    private static byte[] buildSyntheticBin(String pkg, String configJson, String stringJson, String profileJson) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(body);
        dos.writeByte(0xBE);
        writeLenStr(dos, pkg);
        writeEntry(dos, "config.json", "", configJson.getBytes(StandardCharsets.UTF_8));
        writeEntry(dos, "string.json", "", stringJson.getBytes(StandardCharsets.UTF_8));
        writeEntry(dos, "icon_small.png", "assets", new byte[]{1, 2, 3, 4});

        byte[] profileBytes = profileJson.getBytes(StandardCharsets.UTF_8);
        int signLen = profileBytes.length + 32;
        dos.write(profileBytes);
        dos.write("hw signed app   ".getBytes(StandardCharsets.US_ASCII));
        dos.write("1000".getBytes(StandardCharsets.US_ASCII));
        dos.writeInt(signLen);
        dos.write(new byte[8]); // trailing padding completing 32-byte footer
        dos.flush();
        return body.toByteArray();
    }

    private static void writeEntry(DataOutputStream dos, String name, String path, byte[] data) throws Exception {
        writeLenStr(dos, name);
        writeLenStr(dos, path);
        dos.writeLong(data.length);
        dos.write(data);
    }

    private static void writeLenStr(DataOutputStream dos, String s) throws Exception {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        dos.writeInt(bytes.length);
        dos.write(bytes);
    }

    private static void copyFixed(BigInteger v, byte[] dst, int off, int len) {
        byte[] raw = v.toByteArray();
        if (raw.length == len) {
            System.arraycopy(raw, 0, dst, off, len);
        } else if (raw.length > len) {
            System.arraycopy(raw, raw.length - len, dst, off, len);
        } else {
            System.arraycopy(raw, 0, dst, off + (len - raw.length), raw.length);
        }
    }

    private static byte[] buildSelfSignedX509V1(KeyPair kp) throws Exception {
        // ecdsa-with-SHA256 OID: 1.2.840.10045.4.3.2
        byte[] sigAlg = derSeq(derTlv(0x06, new byte[]{0x2A, (byte) 0x86, 0x48, (byte) 0xCE, 0x3D, 0x04, 0x03, 0x02}));
        // CN=Test
        byte[] cnAttr = derSeq(
                derTlv(0x06, new byte[]{0x55, 0x04, 0x03}),
                derTlv(0x0C, "Test".getBytes(StandardCharsets.UTF_8))
        );
        byte[] name = derSeq(derTlv(0x31, cnAttr));
        byte[] validity = derSeq(
                derTlv(0x17, "250101000000Z".getBytes(StandardCharsets.US_ASCII)),
                derTlv(0x17, "350101000000Z".getBytes(StandardCharsets.US_ASCII))
        );
        byte[] tbs = derSeq(
                derTlv(0x02, new byte[]{0x01}),
                sigAlg,
                name,
                validity,
                name,
                kp.getPublic().getEncoded()
        );
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sigBytes = sig.sign();
        byte[] bitStr = new byte[sigBytes.length + 1];
        bitStr[0] = 0x00;
        System.arraycopy(sigBytes, 0, bitStr, 1, sigBytes.length);
        return derSeq(tbs, sigAlg, derTlv(0x03, bitStr));
    }

    private static byte[] derSeq(byte[]... parts) throws Exception {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            inner.write(p);
        }
        return derTlv(0x30, inner.toByteArray());
    }

    private static byte[] derTlv(int tag, byte[] content) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 0x80) {
            out.write(len);
        } else {
            byte[] lenBytes = BigInteger.valueOf(len).toByteArray();
            int start = lenBytes[0] == 0 ? 1 : 0;
            int count = lenBytes.length - start;
            out.write(0x80 | count);
            out.write(lenBytes, start, count);
        }
        out.write(content);
        return out.toByteArray();
    }

    private static String toPem(byte[] der, String label) {
        String b64 = HuaweiBinAppParser.base64Encode(der);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(label).append("-----\n");
        for (int i = 0; i < b64.length(); i += 64) {
            sb.append(b64, i, Math.min(b64.length(), i + 64)).append('\n');
        }
        sb.append("-----END ").append(label).append("-----");
        return sb.toString();
    }
}
