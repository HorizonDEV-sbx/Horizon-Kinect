#!/usr/bin/env python3
"""PC finto per provare la ricerca in rete: risponde a "HZK?" sulla porta UDP 47800 come Horizon Kinect
sul PC (apps/kinect/main.py), indicando il server VNC di prova (porta 15900, immagine hz-vnc-test)."""
import json
import socket
import sys
import time

port = int(sys.argv[1]) if len(sys.argv) > 1 else 15900
info = json.dumps({"app": "horizon-kinect", "name": "PC di prova (Horizon OS)", "port": port,
                   "w": 1920, "h": 1200}).encode()
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
s.bind(("", 47800))
s.settimeout(1.0)
print("PC finto in ascolto su UDP 47800", flush=True)
last = 0.0
while True:
    if time.monotonic() - last >= 2:          # annuncio periodico, come il PC vero
        for b in ["255.255.255.255"] + sys.argv[2:]:
            try:
                s.sendto(info, (b, 47800))
            except OSError:
                pass
        last = time.monotonic()
    try:
        data, addr = s.recvfrom(512)
    except socket.timeout:
        continue
    if data.startswith(b"HZK?"):
        s.sendto(info, addr)
        print("risposto a", addr, flush=True)
