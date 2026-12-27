#!/usr/bin/env bash
# Sign an unsigned Lite Wearable .bin locally on Linux/Android using hap-sign-tool.jar (-inForm bin),
# validate with check-watch-bin.py, and optionally push directly via UltimateGadget's loopback HTTP bridge.
#
# Usage:
#   watch-sdk/tools/sign-watch-bin.sh <unsigned.bin> [output-signed.bin] [bundle-id] [--install]
set -euo pipefail

[ $# -ge 1 ] || { sed -n '2,6p' "$0"; exit 1; }
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
SIGNING_DIR="${SIGNING_DIR:-$HOME/.huawei-signing}"
SIGN_TOOL="${SIGN_TOOL:-$SIGNING_DIR/hap-sign-tool.jar}"

IN_BIN="$1"; shift
OUT_BIN=""
BUNDLE_ARG=""
DO_INSTALL=0
for arg in "$@"; do
  if [ "$arg" = "--install" ]; then
    DO_INSTALL=1
  elif [ -z "$OUT_BIN" ]; then
    OUT_BIN="$arg"
  elif [ -z "$BUNDLE_ARG" ]; then
    BUNDLE_ARG="$arg"
  fi
done
[ -n "$OUT_BIN" ] || OUT_BIN="${IN_BIN%-unsigned.bin}-signed.bin"

[ -f "$IN_BIN" ] || { echo "ERROR: input .bin missing: $IN_BIN" >&2; exit 1; }
[ -f "$SIGN_TOOL" ] || { echo "ERROR: hap-sign-tool.jar missing: $SIGN_TOOL" >&2; exit 1; }
[ -f "$SIGNING_DIR/signing.env" ] || { echo "ERROR: $SIGNING_DIR/signing.env missing. Run init-watch-signing.sh first." >&2; exit 1; }

# shellcheck disable=SC1091
source "$SIGNING_DIR/signing.env"
BUNDLE="${BUNDLE_ARG:-${SIGN_BUNDLE_ID:-com.trespssr.tactix}}"
PROFILE="$SIGNING_DIR/profiles/${BUNDLE}.p7b"
CERT="$SIGNING_DIR/$SIGN_CERT"
KEYSTORE="$SIGNING_DIR/$SIGN_KEYSTORE"
[ -f "$CERT" ] || { echo "ERROR: missing certificate $CERT (download Debug .cer from AppGallery Connect)" >&2; exit 1; }
[ -f "$PROFILE" ] || { echo "ERROR: missing profile $PROFILE (download Debug .p7b from AppGallery Connect)" >&2; exit 1; }

if [ -n "${SIGN_PASSWORD_FILE:-}" ]; then
  PASS="$(cat "$SIGNING_DIR/$SIGN_PASSWORD_FILE")"
else
  PASS="${SIGN_PASSWORD:?signing.env must set SIGN_PASSWORD or SIGN_PASSWORD_FILE}"
fi

java -jar "$SIGN_TOOL" sign-app \
  -mode localSign \
  -keyAlias "$SIGN_KEY_ALIAS" \
  -keyPwd "$PASS" \
  -keystoreFile "$KEYSTORE" \
  -keystorePwd "$PASS" \
  -appCertFile "$CERT" \
  -profileFile "$PROFILE" \
  -inFile "$IN_BIN" \
  -inForm bin \
  -signAlg SHA256withECDSA \
  -outFile "$OUT_BIN"

echo "Signed: $OUT_BIN"
UDID_FLAG=()
if [ -n "${WATCH_UDID:-}" ]; then
  UDID_FLAG=(--udid "$WATCH_UDID")
fi
python3 "$SCRIPT_DIR/check-watch-bin.py" "$OUT_BIN" "${UDID_FLAG[@]}"

if [ "$DO_INSTALL" = "1" ]; then
  python3 "$SCRIPT_DIR/phone-bridge-demo.py" install "$OUT_BIN" --method devassist
fi
