#!/usr/bin/env bash
# Headless CLI builder for HarmonyOS / OpenHarmony API 9 Lite Wearable `.bin` watch apps.
# Linux/macOS equivalent of DevEco Studio's legacy lite build:
#   manifest.json -> ace-loader (webpack lite) -> restool -> haptobin_tool -> optional hap-sign-tool (-inForm bin)
#
# Usage:
#   watch-sdk/tools/build-watch-app.sh watch-sdk/tactix-suite [debug|release]
#
# Environment overrides:
#   OHOS_SDK           OpenHarmony API 9 SDK root (default: ~/.ohos-sdk/9)
#   NODE16             Node.js 16 binary (default: node on PATH)
#   TACTIX_BUNDLE_ID   Override bundleName + module.package in build copy (never dirties git)
#   PHONE_PACKAGE      Override default phone package if __PHONE_PACKAGE__ placeholder is used
#   OUT_DIR            Output directory (default: dist-watch/)
#   SKIP_SIGN=1        Emit unsigned.bin only (default if signing.env missing)
#   SIGNING_DIR        Directory with signing.env & profiles/<bundle>.p7b (default: ~/.huawei-signing)
set -euo pipefail

[ $# -ge 1 ] || { sed -n '2,18p' "$0"; exit 1; }
APP="$(cd "$1" && pwd)"
MODE="${2:-debug}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/../.." && pwd)"
SDK="${OHOS_SDK:-$HOME/.ohos-sdk/9}"
NODE="${NODE16:-$(command -v node || true)}"
OUT_DIR="${OUT_DIR:-$REPO/dist-watch}"
SIGNING_DIR="${SIGNING_DIR:-$HOME/.huawei-signing}"

fail() { echo "ERROR: $*" >&2; exit 1; }
[ -f "$APP/entry/src/main/config.json" ] || fail "config.json missing in $APP/entry/src/main"
[ -d "$SDK/js/build-tools/ace-loader" ] || fail "OpenHarmony SDK js/build-tools/ace-loader missing under $SDK"
[ -n "$NODE" ] || fail "Node.js 16 not found"
command -v java >/dev/null || fail "Java not found"

APP_SLUG="$(basename "$APP")"
BUILD="$APP/build"
MAIN="$BUILD/src/main"
rm -rf "$BUILD"
mkdir -p "$BUILD"/{manifest,loader_out_lite/js/default,cache,lite_bin_source,res,out} "$MAIN"
cp -R "$APP/entry/src/main/." "$MAIN/"

if [ -n "${TACTIX_BUNDLE_ID:-}" ]; then
  python3 - "$MAIN/config.json" "$TACTIX_BUNDLE_ID" <<'EOF'
import json, sys
path, bundle = sys.argv[1], sys.argv[2]
cfg = json.load(open(path, encoding="utf-8"))
cfg["app"]["bundleName"] = bundle
cfg["module"]["package"] = bundle
json.dump(cfg, open(path, "w", encoding="utf-8"), indent=2)
EOF
fi

if [ -n "${PHONE_PACKAGE:-}" ] && [ -f "$MAIN/js/default/common/bridge.js" ]; then
  python3 - "$MAIN/js/default/common/bridge.js" "$PHONE_PACKAGE" <<'EOF'
import re, sys
path, phone_pkg = sys.argv[1], sys.argv[2]
txt = open(path, encoding="utf-8").read()
updated, count = re.subn(
    r"var DEFAULT_PHONE_PACKAGE = '[^']*';",
    f"var DEFAULT_PHONE_PACKAGE = '{phone_pkg}';",
    txt,
    count=1,
)
if count != 1:
    sys.exit("ERROR: DEFAULT_PHONE_PACKAGE not found in bridge.js")
open(path, "w", encoding="utf-8").write(updated)
EOF
fi

python3 - "$MAIN" <<'EOF'
import json, os, re, sys
main = sys.argv[1]
errors = []
cfg = json.load(open(os.path.join(main, "config.json"), encoding="utf-8"))
for perm in cfg.get("module", {}).get("reqPermissions", []):
    used = perm.get("usedScene")
    if not isinstance(used, dict):
        errors.append(f"reqPermissions[{perm.get('name')}] missing usedScene object")
        continue
    ability = used.get("ability")
    when = used.get("when")
    if not isinstance(ability, list) or not ability:
        errors.append(f"reqPermissions[{perm.get('name')}] usedScene.ability must be a non-empty list")
    if when not in ("inuse", "always"):
        errors.append(f"reqPermissions[{perm.get('name')}] usedScene.when must be 'inuse' or 'always'")
js_root = os.path.join(main, "js")
for root, _, files in os.walk(js_root):
    for fn in files:
        fp = os.path.join(root, fn)
        rel = os.path.relpath(fp, main)
        if fn.endswith(".js"):
            txt = open(fp, encoding="utf-8").read()
            if re.search(r"\brouter\.push\s*\(", txt):
                errors.append(f"{rel}: forbidden router.push() (use router.replace())")
            if re.search(r"\brouter\.back\s*\(", txt):
                errors.append(f"{rel}: forbidden router.back() (use router.replace())")
            if re.search(r"\.replace\s*\(\s*/", txt) or re.search(r"\bnew\s+RegExp\b", txt):
                errors.append(f"{rel}: forbidden RegExp literal/constructor (breaks JerryScript TransformJsToBc)")
        elif fn.endswith(".hml"):
            txt = open(fp, encoding="utf-8").read()
            if "{{!" in txt:
                errors.append(f"{rel}: forbidden '{{{{!' negation in Lite Wearable HML")
if errors:
    for e in errors:
        print("LINT ERROR:", e, file=sys.stderr)
    sys.exit(1)
print("Watch SDK static lint: OK")
EOF

{ read -r BUNDLE; read -r NAME; } < <(python3 - "$MAIN" <<'EOF'
import json, sys
main = sys.argv[1]
bundle = json.load(open(f"{main}/config.json", encoding="utf-8"))["app"]["bundleName"]
name = bundle
try:
    for item in json.load(open(f"{main}/resources/base/element/string.json", encoding="utf-8"))["string"]:
        if item["name"] == "app_name":
            name = item["value"]
except FileNotFoundError:
    pass
print(bundle)
print(name.replace("/", "-"))
EOF
)
echo "== Building $NAME ($BUNDLE) [$MODE] =="

echo "1/5 manifest.json"
python3 - "$MAIN/config.json" "$BUILD/manifest/manifest.json" <<'EOF'
import json, sys
c = json.load(open(sys.argv[1], encoding="utf-8"))
ability = c["module"]["abilities"][0]
json.dump({
    "appID": c["app"]["bundleName"],
    "versionName": c["app"]["version"]["name"],
    "versionCode": c["app"]["version"]["code"],
    "minPlatformVersion": c["app"]["apiVersion"]["compatible"],
    "appName": ability.get("label") or ability["name"],
    "deviceType": c["module"]["deviceType"],
    "window": True,
    "pages": c["module"]["js"][0]["pages"],
    "type": ability["type"],
}, open(sys.argv[2], "w", encoding="utf-8"), indent=2)
EOF

# Copy png/jpg assets preserving relative paths without requiring rsync.
python3 - "$MAIN/resources" "$BUILD/lite_bin_source" <<'EOF'
import os, shutil, sys
src, dst = sys.argv[1], sys.argv[2]
for root, _, files in os.walk(src):
    for fn in files:
        if fn.lower().endswith((".png", ".jpg", ".jpeg")):
            rel = os.path.relpath(os.path.join(root, fn), src)
            out = os.path.join(dst, rel)
            os.makedirs(os.path.dirname(out), exist_ok=True)
            shutil.copy2(os.path.join(root, fn), out)
EOF

echo "2/5 ace-loader ($MODE)"
(cd "$SDK/js/build-tools/ace-loader" && \
  aceModuleRoot="$MAIN/js/default" \
  aceModuleBuild="$BUILD/loader_out_lite/js/default" \
  aceManifestPath="$BUILD/manifest/manifest.json" \
  cachePath="$BUILD/cache" \
  img2bin=true \
  iconPath="$BUILD/lite_bin_source" \
  hapMode=$([ "$MODE" = release ] && echo true || echo false) \
  "$NODE" ./node_modules/webpack/bin/webpack.js --config webpack.lite.config.js \
    --env buildMode="$MODE" --env deviceType=liteWearable) > "$BUILD/compile.log" 2>&1 || true

grep -E 'COMPILE RESULT' "$BUILD/compile.log" || true
if grep -q 'COMPILE RESULT:FAIL' "$BUILD/compile.log" || [ ! -f "$BUILD/loader_out_lite/js/default/app.js" ]; then
  grep -E 'ERROR|Error' -A3 "$BUILD/compile.log" || tail -n 40 "$BUILD/compile.log"
  fail "ace-loader compile failed ($BUILD/compile.log)"
fi

echo "3/5 restool"
RESTOOL="$(find "$SDK/toolchains" -name restool -type f | head -n 1 || true)"
[ -n "$RESTOOL" ] || fail "restool not found under $SDK/toolchains"
chmod +x "$RESTOOL"
"$RESTOOL" -i "$MAIN" -p "$BUNDLE" \
  -o "$BUILD/res" -r "$BUILD/res/ResourceTable.txt" -j "$MAIN/config.json" -f | tail -n 2

echo "4/5 haptobin_tool"
HAPTOBIN="$(find "$SDK/js/build-tools" -name haptobin_tool.jar -type f | head -n 1 || true)"
[ -n "$HAPTOBIN" ] || fail "haptobin_tool.jar not found under $SDK/js/build-tools"
LITE="$BUILD/lite_source"
mkdir -p "$LITE/assets/entry"
cp "$BUILD/res/config.json" "$LITE/config.json"
cp -R "$BUILD/loader_out_lite/js" "$LITE/assets/js"
find "$LITE/assets/js" -name '*.map' -delete
find "$LITE/assets/js" -name '*.bc' -delete
rm -rf "$LITE/assets/js/default/_releaseMap"
python3 - "$LITE/assets/js" <<'EOF'
import os, sys
root = sys.argv[1]
bad = []
for dirpath, _, files in os.walk(root):
    for fn in files:
        if fn.endswith(".js"):
            fp = os.path.join(dirpath, fn)
            sz = os.path.getsize(fp)
            rel = os.path.relpath(fp, root)
            print(f"  js bundle: {rel} ({sz} bytes)")
            if sz > 60000:
                bad.append(f"{rel} is {sz} bytes (> 60000 byte Lite Wearable TransformJsToBc limit)")
if bad:
    for b in bad:
        print("SIZE ERROR:", b, file=sys.stderr)
    sys.exit(1)
EOF
[ -d "$BUILD/res/resources" ] && cp -R "$BUILD/res/resources" "$LITE/assets/entry/resources"
cp -R "$BUILD/lite_bin_source/." "$LITE/assets/entry/resources/"
cp "$BUILD/res/resources.index" "$LITE/assets/entry/resources.index"
java -jar "$HAPTOBIN" --project-path "$LITE" --bin-path "$BUILD/out/unsigned.bin" | tail -n 2

mkdir -p "$OUT_DIR"
cp "$BUILD/out/unsigned.bin" "$OUT_DIR/${APP_SLUG}-unsigned.bin"
echo "Wrote: $OUT_DIR/${APP_SLUG}-unsigned.bin"

if [ "${SKIP_SIGN:-0}" = "1" ] || [ ! -f "$SIGNING_DIR/signing.env" ]; then
  echo "Skipping signing (SKIP_SIGN=${SKIP_SIGN:-0}, signing.env present=$([ -f "$SIGNING_DIR/signing.env" ] && echo yes || echo no))."
  exit 0
fi

echo "5/5 hap-sign-tool"
HAPSIGN="$(find "$SDK/toolchains" -name hap-sign-tool.jar -type f | head -n 1 || true)"
[ -n "$HAPSIGN" ] || fail "hap-sign-tool.jar not found under $SDK/toolchains"
SIGN_TOOL="$HAPSIGN" SIGNING_DIR="$SIGNING_DIR" \
  "$SCRIPT_DIR/sign-watch-bin.sh" "$OUT_DIR/${APP_SLUG}-unsigned.bin" "$OUT_DIR/${APP_SLUG}-signed.bin" "$BUNDLE"
