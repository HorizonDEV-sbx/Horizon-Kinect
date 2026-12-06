#!/bin/bash
# Horizon Kinect per Mac e Windows. Si esegue sul Mac (serve il JDK Temurin 21 e Docker):
#   desktop/build.sh
# Produce in desktop/build/:
#   HorizonKinect-VERSIONE-mac.dmg          app universale (Apple Silicon + Intel), Java incluso
#   HorizonKinect-VERSIONE-mac-app.zip      la stessa app (Horizon Kinect.app) in uno zip
#   HorizonKinect-VERSIONE-windows-setup.exe installer per Windows (Start, desktop, disinstallazione)
#   HorizonKinect-VERSIONE-windows-x64.zip  cartella con "Horizon Kinect.exe", Java incluso (senza installare)
# I runtime Java sono ridotti con jlink dai JDK Temurin della stessa versione di quello locale
# (Windows x64 e Mac Intel vengono scaricati una volta in desktop/cache e controllati con lo SHA-256).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
KIN=$(cd "$HERE/.." && pwd)
OUT=$HERE/build CACHE=$HERE/cache
JDK=${JAVA_HOME:-/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home}
JV=21.0.13+9
sum_for() {   # SHA-256 ufficiali (api.adoptium.net) dei JDK $JV
  case $1 in
    windows-x64) echo a4dbaa05fca4bd89d84584e58c459bd732efebb1722af80ab13c6516832004f9 ;;
    mac-x64) echo 9aa1d1c17ae5467a022679e7e0af5c00797d94ac462ed1a46f4db07a8a34a6dd ;;
  esac
}
MODULES=java.base,java.desktop,java.prefs,jdk.crypto.ec
VER=$(sed -n 's/.*String VERSION = "\(.*\)";.*/\1/p' "$HERE/src/org/horizon/kinect/DesktopApp.java")
[[ $("$JDK/bin/java" -version 2>&1) == *"$JV"* ]] || { echo "serve il JDK Temurin $JV in $JDK (o JAVA_HOME)"; exit 1; }
[[ $(uname -m) == arm64 ]] || { echo "lo script va eseguito su un Mac Apple Silicon"; exit 1; }
echo "Horizon Kinect desktop $VER"
rm -rf "$OUT"; mkdir -p "$OUT"/{classes,res,icons} "$CACHE"

# ---------------------------------------------------------------- icone (rsvg-convert nel container)
docker image inspect horizon-kinect-desktop-tools >/dev/null 2>&1 ||
  docker build -q --platform linux/amd64 -t horizon-kinect-desktop-tools "$HERE/windows" >/dev/null
docker run --rm --platform linux/amd64 -v "$KIN":/k horizon-kinect-desktop-tools bash -c '
  set -e; cd /k/desktop/build/icons
  for s in 16 32 48 64 128 256 512 1024; do rsvg-convert -w $s -h $s /k/icon.svg -o $s.png; done
  python3 /k/desktop/windows/make-ico.py horizon-kinect.ico 16.png 32.png 48.png 64.png 128.png 256.png'
cp "$OUT/icons/256.png" "$OUT/res/icon.png"

# ---------------------------------------------------------------- jar
"$JDK/bin/javac" --release 17 -Xlint:-options -encoding UTF-8 -d "$OUT/classes" \
  "$KIN/src/org/horizon/kinect/Rfb.java" "$KIN/src/org/horizon/kinect/Pace.java" "$KIN/src/org/horizon/kinect/Des.java" "$HERE"/src/org/horizon/kinect/*.java
"$JDK/bin/jar" --create --file "$OUT/horizon-kinect.jar" --main-class org.horizon.kinect.DesktopApp \
  -C "$OUT/classes" . -C "$OUT/res" icon.png

# ---------------------------------------------------------------- runtime Java
jdk_for() {   # $1 = windows-x64 | mac-x64: cartella del JDK scaricato
  local t=$1 f d
  case $t in windows-x64) f=$CACHE/jdk-$JV-windows-x64.zip ;; mac-x64) f=$CACHE/jdk-$JV-mac-x64.tar.gz ;; esac
  if [[ ! -f $f ]]; then
    curl -fL --retry 5 --retry-all-errors -C - -o "$f" \
      "https://api.adoptium.net/v3/binary/version/jdk-${JV/+/%2B}/${t%-*}/${t#*-}/jdk/hotspot/normal/eclipse" >&2
  fi
  [[ $(shasum -a 256 "$f" | cut -d' ' -f1) == "$(sum_for "$t")" ]] || { echo "SHA-256 errato: $f" >&2; exit 1; }
  d=$CACHE/jdk-$t
  if [[ ! -d $d ]]; then
    mkdir -p "$d.tmp"
    if [[ $f == *.zip ]]; then unzip -q "$f" -d "$d.tmp"; else tar -xzf "$f" -C "$d.tmp"; fi
    mv "$d.tmp" "$d"
  fi
  find "$d" -maxdepth 4 -type d -name jmods | head -1
}
link() {   # $1 = cartella jmods, $2 = destinazione
  "$JDK/bin/jlink" --module-path "$1" --add-modules "$MODULES" --strip-debug --no-header-files \
    --no-man-pages --compress zip-6 --output "$2"
}
link "$JDK/jmods" "$OUT/runtime-mac-arm64"
link "$(jdk_for mac-x64)" "$OUT/runtime-mac-x64"
link "$(jdk_for windows-x64)" "$OUT/runtime-windows-x64"

# ---------------------------------------------------------------- Mac: Horizon Kinect.app e dmg
APP="$OUT/mac/Horizon Kinect.app"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$OUT/horizon-kinect.jar" "$APP/Contents/Resources/"
cp -R "$OUT/runtime-mac-arm64" "$APP/Contents/Resources/runtime-arm64"
cp -R "$OUT/runtime-mac-x64" "$APP/Contents/Resources/runtime-x64"
ICONSET=$OUT/icons/horizon-kinect.iconset
mkdir -p "$ICONSET"
for s in 16 32 128 256 512; do
  cp "$OUT/icons/$s.png" "$ICONSET/icon_${s}x${s}.png"
  cp "$OUT/icons/$((s * 2)).png" "$ICONSET/icon_${s}x${s}@2x.png" 2>/dev/null || sips -z $((s * 2)) $((s * 2)) "$OUT/icons/1024.png" --out "$ICONSET/icon_${s}x${s}@2x.png" >/dev/null
done
iconutil -c icns "$ICONSET" -o "$APP/Contents/Resources/horizon-kinect.icns"
cat > "$APP/Contents/MacOS/horizon-kinect" <<'EOF'
#!/bin/sh
# Avvia Horizon Kinect con il runtime Java incluso (Apple Silicon o Intel)
R="$(cd "$(dirname "$0")/../Resources" && pwd)"
case "$(uname -m)" in arm64) J="$R/runtime-arm64" ;; *) J="$R/runtime-x64" ;; esac
exec "$J/bin/java" -Xdock:name="Horizon Kinect" -Xdock:icon="$R/horizon-kinect.icns" \
  -Dapple.awt.application.appearance=NSAppearanceNameDarkAqua -jar "$R/horizon-kinect.jar"
EOF
chmod +x "$APP/Contents/MacOS/horizon-kinect"
cat > "$APP/Contents/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleName</key><string>Horizon Kinect</string>
  <key>CFBundleDisplayName</key><string>Horizon Kinect</string>
  <key>CFBundleIdentifier</key><string>org.horizon.kinect</string>
  <key>CFBundleVersion</key><string>$VER</string>
  <key>CFBundleShortVersionString</key><string>$VER</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleExecutable</key><string>horizon-kinect</string>
  <key>CFBundleIconFile</key><string>horizon-kinect</string>
  <key>LSMinimumSystemVersion</key><string>11.0</string>
  <key>NSHighResolutionCapable</key><true/>
  <key>LSApplicationCategoryType</key><string>public.app-category.utilities</string>
  <key>NSLocalNetworkUsageDescription</key>
  <string>Horizon Kinect cerca i PC con Horizon OS nella rete locale e si collega al loro schermo virtuale.</string>
</dict>
</plist>
EOF
codesign --force --deep -s - "$APP"            # firma locale (ad hoc): l'app non è autenticata da Apple
# dmg con la finestra nello stile di Horizon: sfondo (1x e 2x per Retina), icone al loro posto, niente barre.
# dmgbuild (in un venv in desktop/cache) scrive la vista del Finder senza aprire il Finder.
[[ -x $CACHE/venv/bin/dmgbuild ]] || { python3 -m venv "$CACHE/venv" && "$CACHE/venv/bin/pip" install -q dmgbuild==2.0.0; }
"$JDK/bin/java" "$HERE/mac/DmgBackground.java" "$OUT/icons/dmg-bg.png" 1
"$JDK/bin/java" "$HERE/mac/DmgBackground.java" "$OUT/icons/dmg-bg@2x.png" 2
tiffutil -cathidpicheck "$OUT/icons/dmg-bg.png" "$OUT/icons/dmg-bg@2x.png" -out "$OUT/icons/dmg-bg.tiff" >/dev/null
"$CACHE/venv/bin/dmgbuild" -s "$HERE/mac/dmg-settings.py" -D "app=$APP" -D "background=$OUT/icons/dmg-bg.tiff" \
  -D "volicon=$APP/Contents/Resources/horizon-kinect.icns" "Horizon Kinect $VER" "$OUT/HorizonKinect-$VER-mac.dmg" >/dev/null
ditto -c -k --keepParent "$APP" "$OUT/HorizonKinect-$VER-mac-app.zip"   # la .app da sola, in uno zip

# ---------------------------------------------------------------- Windows: cartella con l'exe, zip
W="$OUT/windows/Horizon Kinect"
mkdir -p "$W/app"
cp "$OUT/horizon-kinect.jar" "$W/app/"
cp -R "$OUT/runtime-windows-x64" "$W/runtime"
IFS=. read -r V1 V2 V3 <<<"$VER"
sed "s/@V1@/$V1/g; s/@V2@/$V2/g; s/@V3@/${V3:-0}/g; s/@VER@/$VER/g" "$HERE/windows/launcher.rc" > "$OUT/icons/launcher.rc"
docker run --rm --platform linux/amd64 -v "$KIN":/k horizon-kinect-desktop-tools bash -c '
  set -e; cd /k/desktop/build/icons
  x86_64-w64-mingw32-windres launcher.rc -O coff -o launcher.res
  x86_64-w64-mingw32-gcc -O2 -municode -mwindows -o "/k/desktop/build/windows/Horizon Kinect/Horizon Kinect.exe" \
    /k/desktop/windows/launcher.c launcher.res
  x86_64-w64-mingw32-strip "/k/desktop/build/windows/Horizon Kinect/Horizon Kinect.exe"'
cat > "$W/LEGGIMI.txt" <<EOF
Horizon Kinect $VER per Windows - usa lo schermo di questo computer come secondo schermo del PC con Horizon OS.

1. Estrai tutta la cartella "Horizon Kinect" (per esempio in Documenti) e apri "Horizon Kinect.exe".
2. Se Windows mostra "Windows ha protetto il PC", premi "Ulteriori informazioni" e poi "Esegui comunque".
3. Se il Firewall chiede il permesso per "OpenJDK Platform binary", consenti le reti private:
   serve per trovare il PC nella rete.
4. Sul PC con Horizon OS apri Horizon Kinect e premi Avvia, poi scegli il PC e scrivi il codice.

Aggiornamenti: l'app controlla le nuove versioni e apre la pagina per scaricarle.
https://github.com/HorizonDEV-sbx/Horizon-Kinect
EOF
perl -pi -e 's/\n/\r\n/' "$W/LEGGIMI.txt"     # a capo di Windows
(cd "$OUT/windows" && zip -qr -X "$OUT/HorizonKinect-$VER-windows-x64.zip" "Horizon Kinect")
# installer .exe (NSIS): installa per l'utente, collegamenti in Start e sul desktop, disinstallazione
docker run --rm --platform linux/amd64 -v "$KIN":/k horizon-kinect-desktop-tools \
  makensis -V2 -DVER="$VER" -DSRC="/k/desktop/build/windows/Horizon Kinect" -DICON=/k/desktop/build/icons/horizon-kinect.ico \
  -DOUT="/k/desktop/build/HorizonKinect-$VER-windows-setup.exe" /k/desktop/windows/installer.nsi

ls -l "$OUT"/HorizonKinect-*
