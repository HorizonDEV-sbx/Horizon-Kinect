#!/usr/bin/env python3
"""Aggiorna ios/altstore-source.json, la sorgente AltStore (va bene anche per SideStore) di Horizon Kinect.

    ios/altstore-source.py build/HorizonKinect-0.2.7-ios.ipa

Legge versione, permessi e iOS minimo dall'.ipa, ne calcola dimensione e SHA-256 e mette la versione
in cima alla lista (se c'era già la sostituisce). Il file .ipa va poi caricato nella release vVERSIONE
di Horizon-Kinect con lo stesso nome: è da lì che AltStore lo scarica. Chiamato da build.sh.
"""
import datetime, hashlib, json, os, plistlib, sys, zipfile

REPO = "HorizonDEV-sbx/Horizon-Kinect"
RAW = f"https://raw.githubusercontent.com/{REPO}/main"
HERE = os.path.dirname(os.path.abspath(__file__))
SOURCE = os.path.join(HERE, "altstore-source.json")
ACCENT = "CC4DF0"

ipa = sys.argv[1]
with zipfile.ZipFile(ipa) as z:
    info = plistlib.loads(z.read("Payload/HorizonKinect.app/Info.plist"))
data = open(ipa, "rb").read()
ver = info["CFBundleShortVersionString"]
name = os.path.basename(ipa)
privacy = {k: v for k, v in info.items() if k.startswith("NS") and k.endswith("UsageDescription")}

try:
    src = json.load(open(SOURCE))
except FileNotFoundError:
    src = {}
old = (src.get("apps") or [{}])[0].get("versions", [])

version = {
    "version": ver,
    "buildVersion": info["CFBundleVersion"],
    "date": datetime.date.today().isoformat(),
    "localizedDescription": f"Horizon Kinect {ver} per iPhone e iPad.",
    "downloadURL": f"https://github.com/{REPO}/releases/download/v{ver}/{name}",
    "size": len(data),
    "sha256": hashlib.sha256(data).hexdigest(),
    "minOSVersion": info["MinimumOSVersion"],
}
versions = [version] + [v for v in old if v.get("version") != ver]

src = {
    "name": "Horizon OS",
    "identifier": "org.horizon.altstore",
    "subtitle": "Le app di Horizon OS per iPhone e iPad",
    "description": "Horizon Kinect: usa l'iPhone o l'iPad come secondo schermo del PC con Horizon OS.",
    "iconURL": f"{RAW}/ios/HorizonKinect/Assets.xcassets/AppIcon.appiconset/icon-1024.png",
    "website": f"https://github.com/{REPO}",
    "tintColor": ACCENT,
    "apps": [{
        "name": "Horizon Kinect",
        "bundleIdentifier": info["CFBundleIdentifier"],
        "developerName": "Horizon OS",
        "subtitle": "Il secondo schermo del PC con Horizon OS",
        "localizedDescription": (
            "Usa questo iPhone o iPad come secondo schermo del PC con Horizon OS. Sul PC apri Horizon Kinect "
            "e premi Avvia, poi scegli il PC che compare nell'app e scrivi il codice mostrato sul PC.\n\n"
            "Tocca = clic, tieni premuto = clic destro, trascina = sposta, due dita = scorri, pizzica = zoom. "
            "Su iPad funzionano anche mouse, trackpad e tastiera collegati."),
        "iconURL": f"{RAW}/ios/HorizonKinect/Assets.xcassets/AppIcon.appiconset/icon-1024.png",
        "tintColor": ACCENT,
        "category": "utilities",
        "versions": versions,
        "appPermissions": {"entitlements": [], "privacy": privacy},
    }],
    "news": src.get("news", []),
}
with open(SOURCE, "w") as f:
    json.dump(src, f, ensure_ascii=False, indent=2)
    f.write("\n")
print(f"{SOURCE}: Horizon Kinect {ver} -> {version['downloadURL']}")
