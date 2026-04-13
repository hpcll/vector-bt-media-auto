#!/bin/sh
set -eu

ROOT="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR="$ROOT/build"
STUB_CLASSES="$BUILD_DIR/stub-classes"
MODULE_CLASSES="$BUILD_DIR/module-classes"
DEX_DIR="$BUILD_DIR/dex"
STUB_JAR="$BUILD_DIR/xposed-stubs.jar"
MODULE_JAR="$BUILD_DIR/module.jar"
VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$ROOT/AndroidManifest.xml" | head -n 1)"
APP_SLUG="bt-media-helper"
UNSIGNED_APK="$BUILD_DIR/${APP_SLUG}-v${VERSION_NAME}-unsigned.apk"
ALIGNED_APK="$BUILD_DIR/${APP_SLUG}-v${VERSION_NAME}-aligned.apk"
SIGNED_APK="$BUILD_DIR/${APP_SLUG}-v${VERSION_NAME}.apk"

BUILD_TOOLS="${BUILD_TOOLS:-$HOME/Library/Android/sdk/build-tools/36.1.0}"
JAVAC="${JAVAC:-/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac}"
JAR_TOOL="${JAR_TOOL:-/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/jar}"
SIGNING_ENV="${SIGNING_ENV:-$ROOT/signing/release-signing.env}"

if [ -f "$SIGNING_ENV" ]; then
  # shellcheck disable=SC1090
  . "$SIGNING_ENV"
fi

KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"
STORE_PASSWORD="${STORE_PASSWORD:-android}"
KEY_PASSWORD="${KEY_PASSWORD:-android}"

if [ -z "${ANDROID_JAR:-}" ]; then
  for candidate in \
    "$HOME/Library/Android/sdk/platforms/android-33/android.jar" \
    "$HOME/Library/Android/sdk/platforms/android-34/android.jar" \
    "$HOME/Library/Android/sdk/platforms/android-35/android.jar" \
    "$HOME/Library/Android/sdk/platforms/android-36/android.jar" \
    "$HOME/Library/Android/sdk/platforms/android-36.1/android.jar"
  do
    if [ -f "$candidate" ]; then
      ANDROID_JAR="$candidate"
      break
    fi
  done
fi

if [ ! -f "$ANDROID_JAR" ]; then
  echo "android.jar not found; set ANDROID_JAR=/path/to/android.jar" >&2
  exit 1
fi

rm -rf "$BUILD_DIR"
mkdir -p "$STUB_CLASSES" "$MODULE_CLASSES" "$DEX_DIR"

"$JAVAC" -cp "$ANDROID_JAR" -d "$STUB_CLASSES" $(find "$ROOT/stubs" -name '*.java' | sort)
"$JAR_TOOL" cf "$STUB_JAR" -C "$STUB_CLASSES" .

"$JAVAC" -cp "$ANDROID_JAR:$STUB_JAR" -d "$MODULE_CLASSES" $(find "$ROOT/src" -name '*.java' | sort)
"$JAR_TOOL" cf "$MODULE_JAR" -C "$MODULE_CLASSES" .

"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --output "$DEX_DIR" "$MODULE_JAR"

"$BUILD_TOOLS/aapt" package -f \
  -M "$ROOT/AndroidManifest.xml" \
  -A "$ROOT/assets" \
  -I "$ANDROID_JAR" \
  -F "$UNSIGNED_APK"

cd "$DEX_DIR"
zip -q -j "$UNSIGNED_APK" classes.dex

"$BUILD_TOOLS/zipalign" -f 4 "$UNSIGNED_APK" "$ALIGNED_APK"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass pass:"$STORE_PASSWORD" \
  --key-pass pass:"$KEY_PASSWORD" \
  --out "$SIGNED_APK" \
  "$ALIGNED_APK"

echo "$SIGNED_APK"
