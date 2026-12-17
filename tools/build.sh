#!/bin/bash
# Baut build/riegel.apk ohne Gradle, nur mit Android-Build-Tools und JDK 17.
set -euo pipefail
cd "$(dirname "$0")/.."

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/35.0.0"
PLAT="$SDK/platforms/android-35/android.jar"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
JAVAC="$JAVA_HOME/bin/javac"
KS=keys/riegel.p12
VERSION=$(cat VERSION)

[ -x "$BT/aapt2" ] || { echo "Build-Tools fehlen: $BT"; exit 1; }

if [ ! -f "$KS" ]; then
  # Signaturschlüssel einmalig erzeugen. Ohne ihn lassen sich spätere Updates nicht installieren: sichern!
  mkdir -p keys
  head -c 24 /dev/urandom | base64 | tr -d '/+=' > keys/pass
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -storetype PKCS12 -storepass:file keys/pass \
    -alias riegel -keyalg RSA -keysize 3072 -validity 20000 -dname "CN=Riegel" >/dev/null
  echo "Neuer Signaturschlüssel: $KS (sichern!)"
fi

rm -rf build && mkdir -p build/gen build/classes build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$PLAT" --manifest AndroidManifest.xml --java build/gen \
  --min-sdk-version 33 --target-sdk-version 35 \
  --version-code "$VERSION" --version-name "0.$VERSION" \
  -o build/unsigned.apk build/res.zip
"$JAVAC" -source 17 -target 17 -Xlint:-options -encoding UTF-8 -classpath "$PLAT" -d build/classes \
  $(find src build/gen -name '*.java')
"$BT/d8" --release --lib "$PLAT" --min-api 33 --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass file:keys/pass --out build/riegel.apk build/aligned.apk
echo "OK: build/riegel.apk (Version $VERSION)"
