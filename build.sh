#!/usr/bin/env bash
# Build Storage Vault APK without Gradle.
# Needs: JDK 17, Android SDK build-tools 35.0.0, platform android-35, zip.
# Signing files are NOT in this repo. Put them in ./signing or point
# VAULT_SIGNING_DIR at the private signing folder. Without them the script
# still checks that everything compiles and writes an unsigned APK.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ANDROID_HOME="${ANDROID_HOME:-/tmp/android/sdk}"
JAVA_HOME="${JAVA_HOME:-/tmp/jdk}"
BT="$ANDROID_HOME/build-tools/35.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
VERSION_NAME="${VERSION_NAME:-0.1.0}"
VERSION_CODE="${VERSION_CODE:-1}"
export PATH="$JAVA_HOME/bin:$PATH"

SIGNING_DIR="${VAULT_SIGNING_DIR:-$HERE/signing}"
PROPS="$SIGNING_DIR/keystore.properties"
KEYSTORE="$SIGNING_DIR/storage-vault-release.jks"

for need in "$JAVA_HOME/bin/javac" "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$PLATFORM"; do
  if [ ! -e "$need" ]; then
    echo "Missing build tool: $need" >&2
    echo "Set JAVA_HOME and ANDROID_HOME, or see README.md > Build." >&2
    exit 1
  fi
done

BUILD="$HERE/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$HERE/dist"
SRC="$HERE/app/src/main"
ALIGNED="$BUILD/aligned.apk"

echo "1/7 aapt2 compile"
"$BT/aapt2" compile --dir "$SRC/res" -o "$BUILD/res.zip"

echo "2/7 aapt2 link"
"$BT/aapt2" link -o "$BUILD/base.apk" -I "$PLATFORM" \
  --manifest "$SRC/AndroidManifest.xml" --java "$BUILD/gen" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  "$BUILD/res.zip"

echo "3/7 javac"
"$JAVA_HOME/bin/javac" --release 11 -encoding UTF-8 -classpath "$PLATFORM" -d "$BUILD/classes" \
  $(find "$SRC/java" "$BUILD/gen" -name '*.java')

echo "4/7 d8"
"$BT/d8" --min-api 26 --lib "$PLATFORM" --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

echo "5/7 add dex"
(cd "$BUILD/dex" && zip -q "$BUILD/base.apk" classes.dex)

echo "6/7 align"
"$BT/zipalign" -f 4 "$BUILD/base.apk" "$ALIGNED"

if [ -f "$PROPS" ] && [ -f "$KEYSTORE" ]; then
  STORE_PASS="$(grep '^storePassword=' "$PROPS" | cut -d= -f2-)"
  KEY_PASS="$(grep '^keyPassword=' "$PROPS" | cut -d= -f2-)"
  KS_ALIAS="$(grep '^keyAlias=' "$PROPS" | cut -d= -f2-)"
  if [ -z "$STORE_PASS" ] || [ -z "$KEY_PASS" ]; then
    echo "keystore.properties is missing a password" >&2
    exit 1
  fi
  OUT="$HERE/dist/storage-vault-v${VERSION_NAME}.apk"
  echo "7/7 apksigner"
  "$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
    --ks-pass "pass:$STORE_PASS" --key-pass "pass:$KEY_PASS" \
    --out "$OUT" "$ALIGNED"
  "$BT/apksigner" verify --verbose --print-certs "$OUT"
  echo "Built signed APK: $OUT"
else
  OUT="$HERE/dist/storage-vault-v${VERSION_NAME}-unsigned.apk"
  cp "$ALIGNED" "$OUT"
  echo "Signing files not found in $SIGNING_DIR."
  echo "Built unsigned APK: $OUT (compile check only; it will not install)."
fi
ls -la "$OUT"
