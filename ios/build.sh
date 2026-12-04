#!/bin/bash
# Compila HorizonKinect-VERSIONE-ios.ipa (iPhone e iPad, iOS 16 o successivo) SENZA firma.
#   ios/build.sh          da un Mac con Xcode (xcode-select deve puntare a Xcode.app, non ai Command Line Tools)
# Un .ipa senza firma non si installa così: lo firmano AltStore o Sideloadly con l'Apple ID di chi lo
# installa (vedi "iPhone e iPad" nel README). Qui non servono certificati né account.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=$HERE/build
VER=$(sed -n 's/.*MARKETING_VERSION = \([^;]*\);.*/\1/p' "$HERE/HorizonKinect.xcodeproj/project.pbxproj" | head -1)
[[ -n $VER ]] || { echo "versione non trovata in project.pbxproj"; exit 1; }
xcodebuild -version >/dev/null 2>&1 || { echo "serve Xcode: sudo xcode-select -s /Applications/Xcode.app/Contents/Developer"; exit 1; }

rm -rf "$OUT"; mkdir -p "$OUT"
xcodebuild -project "$HERE/HorizonKinect.xcodeproj" -scheme HorizonKinect -configuration Release \
  -destination 'generic/platform=iOS' -derivedDataPath "$OUT/dd" -archivePath "$OUT/HorizonKinect.xcarchive" \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" -quiet archive
APP=$OUT/HorizonKinect.xcarchive/Products/Applications/HorizonKinect.app
[[ -d $APP ]] || { echo "compilazione fallita: manca $APP"; exit 1; }

mkdir -p "$OUT/Payload"
cp -R "$APP" "$OUT/Payload/"
IPA=HorizonKinect-$VER-ios.ipa
(cd "$OUT" && zip -qry "$IPA" Payload && shasum -a 256 "$IPA" > "$IPA.sha256")
rm -rf "$OUT/Payload" "$OUT/dd"
ls -l "$OUT/$IPA"
cat "$OUT/$IPA.sha256"
python3 "$HERE/altstore-source.py" "$OUT/$IPA"   # sorgente AltStore: va nel commit, l'.ipa nella release v$VER
