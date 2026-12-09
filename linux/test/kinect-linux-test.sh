#!/bin/bash
# Prova di Horizon Kinect per Linux in Docker (Ubuntu 24.04, come Horizon OS Tablet):
# un "PC" finto con schermo virtuale (Xvfb), server VNC con codice (x11vnc) e risposta alla ricerca
# in rete (desktop/test/fake-pc.py). L'app lo trova, si collega, riceve l'immagine e manda tasti.
# Confronta l'immagine ricevuta con lo schermo vero (pc-screen.png) con Tight/JPEG e con raw.
# Uso (dalla cartella kinect):  bash linux/test/kinect-linux-test.sh   → immagini in linux/test/out/
set -euo pipefail
cd "$(dirname "$0")/../.."
mkdir -p linux/test/out
docker run --rm --platform linux/arm64 -v "$PWD":/k:ro -v "$PWD/linux/test/out":/out ubuntu:24.04 bash -c '
set -e
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq >/dev/null
apt-get install -y -qq $(grep -v '^#' /k/linux/build-deps.txt) libvncclient1 qml-module-qtquick2 qml-module-qtquick-window2 \
  qml-module-qtquick-layouts xvfb x11vnc x11-apps netpbm python3 >/dev/null
cp -r /k/linux /tmp/l; cp /k/icon.svg /tmp/icon.svg
cmake -S /tmp/l -B /tmp/b -DCMAKE_BUILD_TYPE=Release >/dev/null && cmake --build /tmp/b -j"$(nproc)" >/dev/null
Xvfb :1 -screen 0 1280x800x24 >/dev/null 2>&1 &
sleep 1; DISPLAY=:1 xeyes -geometry 600x400+300+200 >/dev/null 2>&1 &
x11vnc -storepasswd 12345678 /tmp/pw >/dev/null 2>&1
x11vnc -display :1 -rfbport 5900 -rfbauth /tmp/pw -forever -shared -quiet -o /out/x11vnc.log >/dev/null 2>&1 &
python3 /k/desktop/test/fake-pc.py 5900 >/dev/null 2>&1 &
sleep 2
DISPLAY=:1 xwd -root -silent | xwdtopnm 2>/dev/null | pnmtopng > /out/pc-screen.png   # lo schermo vero del "PC"
r=0
for e in "tight zrle zlib copyrect hextile raw" "raw"; do
  echo "--- codifiche: $e"
  HORIZON_KINECT_ENCODINGS="$e" QT_QPA_PLATFORM=offscreen QT_QUICK_BACKEND=software HORIZON_KINECT_QML=/k/linux/test/selftest.qml \
    timeout 60 /tmp/b/horizon-kinect 12345678 2>&1 | grep -E "PROVA|stato: Coll" || r=1
  cp /out/kinect-linux.png "/out/kinect-linux-${e%% *}.png"
done
echo "--- dal server VNC:"; grep -i -E "client|password|auth|key" /out/x11vnc.log | tail -6
exit $r
'
