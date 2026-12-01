#!/bin/bash
# Compila HorizonKinect-VERSIONE.apk senza Gradle (aapt + javac + dx + apksigner, strumenti di Ubuntu).
#   ./build.sh                 dal Mac/Linux: usa Docker (immagine horizon-tablet-tools, dal Dockerfile qui)
# Chiave di firma: keys/horizon-tablet.jks e keys/horizon-tablet.pass (esclusi da git), oppure la
# cartella indicata da HORIZON_KEYS. Le versioni successive vanno firmate con la stessa chiave.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
if [[ ! -f /.dockerenv ]]; then
  KEYS=${HORIZON_KEYS:-$HERE/keys}
  [[ -d $KEYS ]] || KEYS=$HERE/../../keys          # dentro Horizon-OS (tablet/kinect)
  mkdir -p "$KEYS"
  docker image inspect horizon-tablet-tools >/dev/null 2>&1 || docker build --platform linux/amd64 -t horizon-tablet-tools "$HERE"
  exec docker run --rm --platform linux/amd64 -v "$HERE":/src -v "$(cd "$KEYS" && pwd)":/keys horizon-tablet-tools bash /src/build.sh
fi
SRC=/src KEYS=/keys
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
OUT=$SRC/build
if [[ ! -f $KEYS/horizon-tablet.jks ]]; then
  head -c 24 /dev/urandom | base64 | tr -d '/+=' > "$KEYS/horizon-tablet.pass"
  keytool -genkeypair -keystore "$KEYS/horizon-tablet.jks" -alias horizon -keyalg RSA -keysize 3072 \
    -validity 10000 -storepass "$(cat "$KEYS/horizon-tablet.pass")" -dname "CN=Horizon OS Tablet" >/dev/null 2>&1
  echo "creata la chiave $KEYS/horizon-tablet.jks: fanne una copia, serve per gli aggiornamenti"
fi
MIN=$(sed -n 's/.*android:minSdkVersion="\([0-9]*\)".*/\1/p' "$SRC/AndroidManifest.xml" | head -1)
VER=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$SRC/AndroidManifest.xml" | head -1)
rm -rf "$OUT"; mkdir -p "$OUT"/{res/drawable,classes,gen}
rsvg-convert -w 192 -h 192 "$SRC/icon.svg" -o "$OUT/res/drawable/ic_launcher.png"
aapt package -f -m -J "$OUT/gen" -M "$SRC/AndroidManifest.xml" -S "$OUT/res" -I "$JAR" \
  --min-sdk-version "$MIN" --target-sdk-version 34 -F "$OUT/unsigned.apk"
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d "$OUT/classes" \
  $(find "$SRC/src" "$OUT/gen" -name '*.java') 2>&1 | grep -v -E 'warning: \[options\]|^[0-9]+ warnings?$' || true
[[ -n $(find "$OUT/classes" -name '*.class' | head -1) ]] || { echo "compilazione fallita"; exit 1; }
dalvik-exchange --dex --min-sdk-version="$MIN" --output="$OUT/classes.dex" "$OUT/classes"
(cd "$OUT" && zip -q -j unsigned.apk classes.dex)
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$KEYS/horizon-tablet.jks" --ks-key-alias horizon --ks-pass "file:$KEYS/horizon-tablet.pass" \
  --out "$OUT/HorizonKinect-$VER.apk" "$OUT/aligned.apk"
apksigner verify "$OUT/HorizonKinect-$VER.apk"
ls -l "$OUT/HorizonKinect-$VER.apk"
