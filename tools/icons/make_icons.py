#!/usr/bin/env python3
"""Builds the app icons from the logo grid in AppLogo.kt (single source of truth).

Outputs:
  desktop/src/main/resources/icons/app-{16..1024}.png   window/taskbar icon at runtime
  desktop/packaging/icon.icns, icon.ico, icon.png        installer icons (jpackage)
Needs only Python 3 and, for .icns, macOS' built-in `iconutil`.
"""
import os, re, struct, subprocess, sys, tempfile, zlib

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
KT = os.path.join(ROOT, "desktop/src/main/kotlin/dev/visualpakku/desktop/ui/AppLogo.kt")
RES = os.path.join(ROOT, "desktop/src/main/resources/icons")
PKG = os.path.join(ROOT, "desktop/packaging")

src = open(KT, encoding="utf-8").read()
grid_src = src[src.index("BEGIN GRID"):src.index("END GRID")]
ROWS = re.findall(r'"([^"]{16})"', grid_src)
assert len(ROWS) == 16, len(ROWS)
PAL = {k: tuple(int(rgb[i:i + 2], 16) for i in (0, 2, 4)) for k, rgb in re.findall(r"'(\w)' to Color\(0xFF([0-9A-Fa-f]{6})\)", src)}
TILE = (27, 27, 32)        # deepslate, like the intro background

def png(w, h, pixels):
    raw = b"".join(b"\x00" + bytes(c for px in pixels[y * w:(y + 1) * w] for c in px) for y in range(h))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")

def render(size):
    """Small sizes: the block alone (pixel-exact). Larger: block on a rounded deepslate tile."""
    px = [(0, 0, 0, 0)] * (size * size)
    tiled = size >= 64
    if tiled:
        r = size * 0.22; inset = size * 0.06
        for y in range(size):
            for x in range(size):
                # rounded square with simple 4x4 supersampled edges
                cov = 0
                for sy in range(4):
                    for sx in range(4):
                        fx, fy = x + (sx + .5) / 4, y + (sy + .5) / 4
                        lo, hi = inset, size - inset
                        cx = min(max(fx, lo + r), hi - r); cy = min(max(fy, lo + r), hi - r)
                        if lo <= fx <= hi and lo <= fy <= hi and (fx - cx) ** 2 + (fy - cy) ** 2 <= r * r: cov += 1
                if cov:
                    px[y * size + x] = (*TILE, int(255 * cov / 16))
        scale = int((size * 0.62) // 16)
    else:
        scale = size // 16
    off = (size - 16 * scale) // 2
    for gy, row in enumerate(ROWS):
        for gx, ch in enumerate(row):
            if ch not in PAL: continue
            for y in range(off + gy * scale, off + (gy + 1) * scale):
                for x in range(off + gx * scale, off + (gx + 1) * scale):
                    px[y * size + x] = (*PAL[ch], 255)
    return png(size, size, px)

os.makedirs(RES, exist_ok=True); os.makedirs(PKG, exist_ok=True)
sizes = [16, 32, 48, 64, 128, 256, 512, 1024]
data = {s: render(s) for s in sizes}
for s in (16, 32, 64, 128, 256, 512):
    open(os.path.join(RES, f"app-{s}.png"), "wb").write(data[s])
open(os.path.join(PKG, "icon.png"), "wb").write(data[512])

# Windows .ico with embedded PNGs
ico_sizes = [16, 32, 48, 64, 128, 256]
header = struct.pack("<HHH", 0, 1, len(ico_sizes)); entries = b""; blobs = b""; offset = 6 + 16 * len(ico_sizes)
for s in ico_sizes:
    b = data[s]
    entries += struct.pack("<BBBBHHII", 0 if s == 256 else s, 0 if s == 256 else s, 0, 0, 1, 32, len(b), offset)
    blobs += b; offset += len(b)
open(os.path.join(PKG, "icon.ico"), "wb").write(header + entries + blobs)

# macOS .icns via iconutil
if sys.platform == "darwin":
    with tempfile.TemporaryDirectory() as tmp:
        iconset = os.path.join(tmp, "app.iconset"); os.makedirs(iconset)
        for base in (16, 32, 128, 256, 512):
            open(os.path.join(iconset, f"icon_{base}x{base}.png"), "wb").write(data[base])
            open(os.path.join(iconset, f"icon_{base}x{base}@2x.png"), "wb").write(data[base * 2])
        subprocess.run(["iconutil", "-c", "icns", iconset, "-o", os.path.join(PKG, "icon.icns")], check=True)
print("icons written:", RES, PKG)
