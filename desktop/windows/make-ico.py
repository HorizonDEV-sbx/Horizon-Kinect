#!/usr/bin/env python3
"""Unisce dei PNG in un .ico (formato con PNG dentro, Windows Vista e successivi): make-ico.py out.ico a.png b.png …"""
import struct
import sys

out, pngs = sys.argv[1], sys.argv[2:]
data = [open(p, "rb").read() for p in pngs]
head = struct.pack("<HHH", 0, 1, len(data))
offset = 6 + 16 * len(data)
entries = b""
for d in data:
    w, h = struct.unpack(">II", d[16:24])
    entries += struct.pack("<BBBBHHII", w % 256, h % 256, 0, 0, 1, 32, len(d), offset)
    offset += len(d)
open(out, "wb").write(head + entries + b"".join(data))
