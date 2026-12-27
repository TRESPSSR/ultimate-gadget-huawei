#!/usr/bin/env bash
# One-time local key + CSR generator for Huawei Watch GT 5 Pro Lite Wearable signing.
# Keeps all private keys strictly outside git under ~/.huawei-signing/ (0700 / 0600).
set -euo pipefail

SIGNING_DIR="${SIGNING_DIR:-$HOME/.huawei-signing}"
KEY_ALIAS="${KEY_ALIAS:-tactixkey}"
BUNDLE_ID="${BUNDLE_ID:-com.trespssr.tactix}"
mkdir -p "$SIGNING_DIR/profiles"
chmod 700 "$SIGNING_DIR"

PASS_FILE="$SIGNING_DIR/password.txt"
P12_FILE="$SIGNING_DIR/tactix.p12"
CSR_FILE="$SIGNING_DIR/tactix.csr"
SIGN_ENV="$SIGNING_DIR/signing.env"
HAPSIGN="${SIGN_TOOL:-$SIGNING_DIR/hap-sign-tool.jar}"

if [ ! -f "$PASS_FILE" ]; then
  openssl rand -hex 12 | tr -d '\n' > "$PASS_FILE"
  chmod 600 "$PASS_FILE"
fi
PASS="$(cat "$PASS_FILE")"

if [ ! -f "$P12_FILE" ] || [ ! -f "$CSR_FILE" ]; then
  if [ -f "$HAPSIGN" ]; then
    echo "Generating EC P-256 keystore and CSR with hap-sign-tool.jar..."
    java -jar "$HAPSIGN" generate-keypair \
      -keyAlias "$KEY_ALIAS" -keyAlg ECC -keySize NIST-P-256 \
      -keystoreFile "$P12_FILE" -keyPwd "$PASS" -keystorePwd "$PASS"
    java -jar "$HAPSIGN" generate-csr \
      -keyAlias "$KEY_ALIAS" -keyPwd "$PASS" \
      -keystoreFile "$P12_FILE" -keystorePwd "$PASS" \
      -subject "C=US,O=TRESPSSR,OU=Tactix,CN=$KEY_ALIAS" \
      -signAlg SHA256withECDSA -outFile "$CSR_FILE"
  else
    echo "hap-sign-tool.jar not found at $HAPSIGN; using keytool (EC P-256 PKCS12)..."
    rm -f "$P12_FILE"
    keytool -genkeypair -storetype PKCS12 \
      -keystore "$P12_FILE" -alias "$KEY_ALIAS" \
      -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 9125 \
      -storepass "$PASS" -keypass "$PASS" \
      -dname "CN=$KEY_ALIAS,OU=Tactix,O=TRESPSSR,C=US"
    keytool -certreq -keystore "$P12_FILE" -alias "$KEY_ALIAS" \
      -storepass "$PASS" -keypass "$PASS" -file "$CSR_FILE"
  fi
  chmod 600 "$P12_FILE" "$CSR_FILE"
fi

cat > "$SIGN_ENV" <<EOF
SIGN_KEY_ALIAS=$KEY_ALIAS
SIGN_KEYSTORE=tactix.p12
SIGN_CERT=cert.cer
SIGN_PASSWORD_FILE=password.txt
SIGN_BUNDLE_ID=$BUNDLE_ID
EOF
chmod 600 "$SIGN_ENV"

DEV_UDID=""
if command -v android-su >/dev/null 2>&1; then
  DEV_UDID="$(android-su -c "grep -h 'identity_developer_udid' /data/data/com.qtekfun.ultimategadget.play/shared_prefs/huawei_coordinator_capabilities_*.xml 2>/dev/null | head -n1" 2>/dev/null | sed -n 's/.*>\([^<]*\)<.*/\1/p' || true)"
fi

echo ""
echo "=== Signing kit ready in $SIGNING_DIR ==="
echo "  Keystore: $P12_FILE"
echo "  CSR:      $CSR_FILE"
[ -n "$DEV_UDID" ] && echo "  Watch Developer UDID: $DEV_UDID"
echo ""
echo "One-time AppGallery Connect steps (~5 min in browser):"
echo "  1. Open https://developer.huawei.com -> AppGallery Connect -> Certificates, App IDs & Profiles"
echo "  2. Certificates -> New -> Type: Debug -> Upload $CSR_FILE -> save downloaded .cer as $SIGNING_DIR/cert.cer"
echo "  3. Devices -> Add -> Type: Sports watch -> paste Developer UDID${DEV_UDID:+ ($DEV_UDID)}"
echo "  4. My Projects -> Add app (HarmonyOS, Sports watch, package: $BUNDLE_ID) -> Profiles -> Add Debug profile"
echo "     -> save downloaded .p7b as $SIGNING_DIR/profiles/${BUNDLE_ID}.p7b"
echo ""
echo "Then sign & install anytime with:"
echo "  watch-sdk/tools/sign-watch-bin.sh dist-watch/tactix-suite-unsigned.bin --install"
