#!/usr/bin/env bash
set -euo pipefail

APP_DIR="/sdcard/Download/StoryStudio/storyboard_app"
BUILD_DIR="$HOME/.storyboard_build"
SDK="$HOME/android-sdk"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
AAPT2="$(which aapt2)"
D8="$SDK/build-tools/35.0.0/d8"
ZIPALIGN="$(which zipalign)"
APKSIGNER="$(which apksigner)"
KEYSTORE="$HOME/.debug.keystore"
DIST_APK="$APP_DIR/dist/StoryBoard.apk"

mkdir -p "$BUILD_DIR/res_flat" "$BUILD_DIR/gen" "$BUILD_DIR/obj" "$BUILD_DIR/dex" "$APP_DIR/dist"
rm -rf "$BUILD_DIR/res_flat/"* "$BUILD_DIR/gen/"* "$BUILD_DIR/obj/"* "$BUILD_DIR/dex/"*

echo "[1/5] Compiling resources with aapt2..."
"$AAPT2" compile --dir "$APP_DIR/res" -o "$BUILD_DIR/res_flat/res.zip"

echo "[2/5] Linking resources & generating R.java..."
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  --java "$BUILD_DIR/gen" \
  -o "$BUILD_DIR/unaligned.apk" \
  "$BUILD_DIR/res_flat/res.zip"

echo "[3/5] Compiling Java sources..."
javac -source 11 -target 11 \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD_DIR/obj" \
  $(find "$APP_DIR/src" "$BUILD_DIR/gen" -name "*.java")

echo "[4/5] Converting bytecode to DEX with d8..."
"$D8" --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" \
  $(find "$BUILD_DIR/obj" -name "*.class")

echo "[5/5] Packaging, aligning & signing StoryBoard.apk..."
cp "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/with_dex.apk"
(cd "$BUILD_DIR/dex" && zip -q "$BUILD_DIR/with_dex.apk" classes*.dex)

"$ZIPALIGN" -f 4 "$BUILD_DIR/with_dex.apk" "$BUILD_DIR/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  keytool -genkey -v -keystore "$KEYSTORE" -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=StoryStudio,O=Studio,C=BD"
fi

"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "$DIST_APK" \
  "$BUILD_DIR/aligned.apk"

"$APKSIGNER" verify --verbose "$DIST_APK" | head -n 5
ls -lh "$DIST_APK"
echo "BUILD_SUCCESS: $DIST_APK"
