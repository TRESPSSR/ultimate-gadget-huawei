#!/usr/bin/env python3
"""Validate a signed Huawei Lite Wearable .bin package (stdlib Python 3).

Checks:
  - 0xBE magic header
  - Optional 32-byte signature trailer ("hw signed app   " + "1000" + uint32 len)
  - Entries list, config.json metadata, and icon_small.{bin,png}
  - Signing profile JSON ({"version-name"...}) in tail 64 KiB
  - debug-info.device-ids matching optional --udid
  - Wear Engine fingerprint: <package>_<base64(0x04 || X || Y)>
"""

import argparse
import base64
import json
import struct
import sys

BIN_APP_MAGIC = 0xBE
SIGN_HEADER_LEN = 32
SIGN_MAGIC = b"hw signed app   "
SIGN_VERSION = b"1000"
PROFILE_MARKER = b'{"version-name"'
MAX_TAIL_BYTES = 64 * 1024
EC_PUBKEY_OID = bytes([0x06, 0x07, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x02, 0x01])


def read_der_tlv(data: bytes, offset: int):
    tag = data[offset]
    offset += 1
    first = data[offset]
    offset += 1
    if first & 0x80 == 0:
        length = first
    else:
        num = first & 0x7F
        length = int.from_bytes(data[offset : offset + num], "big")
        offset += num
    end = offset + length
    if end > len(data):
        raise ValueError("Truncated DER element")
    return tag, data[offset:end], end


def extract_ec_uncompressed_b64(pem: str):
    lines = [
        ln.strip()
        for ln in pem.replace("\r", "").split("\n")
        if ln.strip() and not ln.strip().startswith("-----")
    ]
    if not lines:
        return None
    der = base64.b64decode("".join(lines))
    # Certificate -> TBSCertificate -> SubjectPublicKeyInfo
    _, cert_body, _ = read_der_tlv(der, 0)
    _, tbs_body, _ = read_der_tlv(cert_body, 0)

    pos = 0
    tag, _, next_pos = read_der_tlv(tbs_body, pos)
    if tag == 0xA0:  # optional v3 [0] version
        pos = next_pos
    # Skip serialNumber, signature, issuer, validity, subject (5 elements)
    for _ in range(5):
        _, _, pos = read_der_tlv(tbs_body, pos)
    # SubjectPublicKeyInfo SEQUENCE
    spki_tag, spki_body, _ = read_der_tlv(tbs_body, pos)
    if spki_tag != 0x30:
        return None
    alg_tag, alg_body, alg_end = read_der_tlv(spki_body, 0)
    if alg_tag != 0x30 or EC_PUBKEY_OID not in alg_body:
        return None
    bit_tag, bit_body, _ = read_der_tlv(spki_body, alg_end)
    if bit_tag != 0x03 or len(bit_body) < 2 or bit_body[0] != 0x00:
        return None
    ec_point = bit_body[1:]
    if not ec_point or ec_point[0] != 0x04:
        return None
    return base64.b64encode(ec_point).decode("ascii")


def find_balanced_json_end(data: bytes, start: int) -> int:
    depth = 0
    in_str = False
    esc = False
    for i in range(start, len(data)):
        b = data[i]
        if in_str:
            if esc:
                esc = False
            elif b == ord("\\"):
                esc = True
            elif b == ord('"'):
                in_str = False
        else:
            if b == ord('"'):
                in_str = True
            elif b == ord("{"):
                depth += 1
            elif b == ord("}"):
                depth -= 1
                if depth == 0:
                    return i + 1
    return -1


def parse_bin(raw: bytes):
    if not raw or raw[0] != BIN_APP_MAGIC:
        raise ValueError("Invalid magic byte (expected 0xBE)")

    has_trailer = False
    sign_len = 0
    if len(raw) >= SIGN_HEADER_LEN:
        tail = raw[-SIGN_HEADER_LEN:]
        if tail[:16] == SIGN_MAGIC and tail[16:20] == SIGN_VERSION:
            declared_len = struct.unpack(">I", tail[20:24])[0]
            if 0 < declared_len <= len(raw):
                has_trailer = True
                sign_len = declared_len

    limit = len(raw) - sign_len
    pos = 1

    def read_str(allow_empty=False):
        nonlocal pos
        if pos + 4 > limit:
            raise ValueError("Truncated string length")
        n = struct.unpack(">I", raw[pos : pos + 4])[0]
        pos += 4
        if (n < 0 if allow_empty else n <= 0) or pos + n > limit:
            raise ValueError("Invalid string length")
        s = raw[pos : pos + n].decode("utf-8", errors="replace")
        pos += n
        return s

    pkg = read_str()
    entries = {}
    has_small_icon = False
    while pos < limit:
        fname = read_str()
        _fpath = read_str(allow_empty=True)
        if pos + 8 > limit:
            raise ValueError("Truncated data length")
        dlen = struct.unpack(">Q", raw[pos : pos + 8])[0]
        pos += 8
        if dlen == 0 or pos + dlen > limit:
            raise ValueError(f"Invalid data length for {fname}")
        content = raw[pos : pos + dlen]
        pos += dlen
        entries[fname] = content
        if fname in ("icon_small.bin", "icon_small.png"):
            has_small_icon = True

    app_name = None
    version_name = None
    version_code = None
    vendor = None
    permission_issues = []
    if "config.json" in entries:
        cfg = json.loads(entries["config.json"].decode("utf-8", errors="replace"))
        app_obj = cfg.get("app", {})
        vendor = app_obj.get("vendor")
        ver = app_obj.get("version", {})
        version_name = ver.get("name")
        version_code = ver.get("code")
        module_obj = cfg.get("module", {})
        abilities = module_obj.get("abilities", [])
        if abilities:
            lbl = str(abilities[0].get("label", "")).strip()
            if lbl and not lbl.startswith("$string:"):
                app_name = lbl
        if "reqPermissions" in module_obj:
            req_perms = module_obj.get("reqPermissions")
            if not isinstance(req_perms, list):
                permission_issues.append("reqPermissions must be a list")
            else:
                for i, perm in enumerate(req_perms):
                    if not isinstance(perm, dict):
                        permission_issues.append(f"reqPermissions[{i}] must be an object")
                        continue
                    pname = perm.get("name")
                    preason = perm.get("reason")
                    used_scene = perm.get("usedScene")
                    if not isinstance(pname, str) or not pname.strip():
                        permission_issues.append(f"reqPermissions[{i}] missing name")
                    elif len(pname.encode("utf-8")) > 63:
                        permission_issues.append(f"reqPermissions[{i}] name exceeds 63 bytes")
                    if not isinstance(preason, str) or not preason.strip():
                        permission_issues.append(f"reqPermissions[{i}] missing reason")
                    elif len(preason.encode("utf-8")) > 127:
                        permission_issues.append(f"reqPermissions[{i}] reason exceeds 127 bytes")
                    when = used_scene.get("when") if isinstance(used_scene, dict) else None
                    if when not in ("inuse", "always"):
                        label = pname if isinstance(pname, str) and pname.strip() else f"reqPermissions[{i}]"
                        permission_issues.append(f"{label} missing usedScene.when (inuse|always)")
    if not app_name and "string.json" in entries:
        strings = json.loads(entries["string.json"].decode("utf-8", errors="replace"))
        for item in strings.get("string", []):
            if item.get("name") == "app_name" and item.get("value"):
                app_name = item["value"]
                break

    profile_type = "unknown"
    allowed_udids = []
    pubkey_b64 = None
    fingerprint = None
    tail_start = max(0, len(raw) - MAX_TAIL_BYTES)
    idx = raw.find(PROFILE_MARKER, tail_start)
    if idx >= 0:
        end = find_balanced_json_end(raw, idx)
        if end > idx:
            profile = json.loads(raw[idx:end].decode("utf-8", errors="replace"))
            profile_type = profile.get("type", "unknown")
            allowed_udids = [
                str(u).strip()
                for u in profile.get("debug-info", {}).get("device-ids", [])
                if str(u).strip()
            ]
            binfo = profile.get("bundle-info", {})
            pem = binfo.get("development-certificate") or binfo.get("distribution-certificate")
            if pem:
                pubkey_b64 = extract_ec_uncompressed_b64(pem)
                if pubkey_b64 and pkg:
                    fingerprint = f"{pkg}_{pubkey_b64}"

    return {
        "package": pkg,
        "appName": app_name or pkg,
        "versionName": version_name,
        "versionCode": version_code,
        "vendor": vendor,
        "entryCount": len(entries),
        "hasSmallIcon": has_small_icon,
        "hasSignatureTrailer": has_trailer,
        "permissionIssues": permission_issues,
        "profileType": profile_type,
        "allowedUdids": allowed_udids,
        "developerPublicKeyBase64": pubkey_b64,
        "wearEngineFingerprint": fingerprint,
    }


def main():
    parser = argparse.ArgumentParser(description="Inspect a signed Huawei Lite Wearable .bin package.")
    parser.add_argument("bin_path", help="Path to .bin file")
    parser.add_argument("--udid", help="Check if this Developer/Security UDID is allowed in the profile")
    parser.add_argument("--json", action="store_true", help="Emit JSON output")
    args = parser.parse_args()

    with open(args.bin_path, "rb") as f:
        info = parse_bin(f.read())

    udid_ok = None
    if args.udid:
        needle = args.udid.strip().upper()
        udid_ok = any(u.upper() == needle for u in info["allowedUdids"])
        info["udidMatch"] = udid_ok

    if args.json:
        print(json.dumps(info, indent=2))
    else:
        print(f"Package:             {info['package']}")
        print(f"App Name:            {info['appName']}")
        print(f"Version:             {info['versionName']} (code {info['versionCode']})")
        print(f"Vendor:              {info['vendor']}")
        print(f"Entries:             {info['entryCount']}")
        print(f"icon_small:          {'OK' if info['hasSmallIcon'] else 'MISSING'}")
        print(f"Signature Trailer:   {'OK' if info['hasSignatureTrailer'] else 'MISSING'}")
        if info["permissionIssues"]:
            print(f"Permissions:         INVALID ({'; '.join(info['permissionIssues'])})")
        else:
            print("Permissions:         OK")
        print(f"Profile Type:        {info['profileType']}")
        print(f"Allowed UDIDs:       {len(info['allowedUdids'])}")
        for u in info["allowedUdids"]:
            print(f"  - {u}")
        if info["wearEngineFingerprint"]:
            print(f"WearEngine FP:       {info['wearEngineFingerprint']}")
        if udid_ok is not None:
            print(f"UDID Check:          {'MATCH' if udid_ok else 'MISMATCH'}")

    failed = (
        (not info["hasSignatureTrailer"])
        or (not info["hasSmallIcon"])
        or bool(info["permissionIssues"])
        or (udid_ok is False)
    )
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
