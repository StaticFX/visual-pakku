#!/usr/bin/env python3
"""Builds the Windows installer artwork (Inno Setup wizard images) from the logo grid in AppLogo.kt.

Outputs (24-bit BMP, what Inno Setup expects), 100 % and 200 % scale:
  desktop/packaging/windows/wizard.bmp, wizard-2x.bmp              left panel of the welcome/finish pages (164x314)
  desktop/packaging/windows/wizard-small.bmp, wizard-small-2x.bmp  top-right corner of the other pages (55x55)

The look follows the app: deepslate background, the grass block, a row of dirt/stone pixels at the
bottom like a cut through the ground. No text (Inno draws the titles). Needs only Python 3.
"""
import os, random, re, struct

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
KT = os.path.join(ROOT, "desktop/src/main/kotlin/dev/visualpakku/desktop/ui/AppLogo.kt")
OUT = os.path.join(ROOT, "desktop/packaging/windows")

src = open(KT, encoding="utf-8").read()
ROWS = re.findall(r'"([^"]{16})"', src[src.index("BEGIN GRID"):src.index("END GRID")])
PAL = {k: tuple(int(rgb[i:i + 2], 16) for i in (0, 2, 4)) for k, rgb in re.findall(r"'(\w)' to Color\(0xFF([0-9A-Fa-f]{6})\)", src)}
BG = (20, 20, 23)          # the app's window background
DEEP = (27, 27, 32)
DIRT = [(0x6B, 0x4A, 0x2F), (0x5A, 0x3D, 0x26), (0x79, 0x55, 0x36)]
STONE = [(0x3A, 0x3A, 0x40), (0x33, 0x33, 0x39), (0x44, 0x44, 0x4B)]
GRASS = [(0x5D, 0x9C, 0x3B), (0x6F, 0xB3, 0x48)]


def bmp(w, h, px):
    """24-bit bottom-up BMP; rows padded to 4 bytes."""
    pad = (4 - (w * 3) % 4) % 4
    rows = b"".join(b"".join(bytes((b, g, r)) for (r, g, b) in px[y * w:(y + 1) * w]) + b"\0" * pad for y in reversed(range(h)))
    header = b"BM" + struct.pack("<IHHI", 54 + len(rows), 0, 0, 54)
    info = struct.pack("<IiiHHIIiiII", 40, w, h, 1, 24, 0, len(rows), 2835, 2835, 0, 0)
    return header + info + rows


def canvas(w, h):
    return [BG] * (w * h)


def rect(px, w, x0, y0, x1, y1, c):
    for y in range(max(0, y0), y1):
        for x in range(max(0, x0), min(w, x1)):
            px[y * w + x] = c


def logo(px, w, ox, oy, scale):
    for gy, row in enumerate(ROWS):
        for gx, ch in enumerate(row):
            if ch in PAL:
                rect(px, w, ox + gx * scale, oy + gy * scale, ox + (gx + 1) * scale, oy + (gy + 1) * scale, PAL[ch])


def wizard(scale):
    w, h = 164 * scale, 314 * scale
    px = canvas(w, h)
    rnd = random.Random(7)
    # ground cut at the bottom: a grass edge, dirt, then stone, in chunky pixels
    cell = 6 * scale
    top = h - 13 * cell
    for gy in range((h - top) // cell + 1):
        for gx in range(w // cell + 1):
            y = top + gy * cell
            depth = gy
            if depth == 0: c = rnd.choice(GRASS)
            elif depth < 5: c = rnd.choice(DIRT)
            else: c = rnd.choice(STONE)
            rect(px, w, gx * cell, y, (gx + 1) * cell, min(h, y + cell), c)
    # a few loose pixels drifting up from the ground
    for _ in range(14):
        x = rnd.randrange(0, w // cell) * cell; y = top - rnd.randrange(2, 16) * cell
        rect(px, w, x, y, x + cell // 2, y + cell // 2, rnd.choice(DIRT + GRASS))
    # the block, large, in the upper half
    s = 6 * scale
    logo(px, w, (w - 16 * s) // 2, 64 * scale, s)
    return bmp(w, h, px)


def small(scale):
    w = h = 55 * scale
    px = canvas(w, h)
    s = 3 * scale
    logo(px, w, (w - 16 * s) // 2, (h - 16 * s) // 2, s)
    return bmp(w, h, px)


os.makedirs(OUT, exist_ok=True)
for name, data in {
    "wizard.bmp": wizard(1), "wizard-2x.bmp": wizard(2),
    "wizard-small.bmp": small(1), "wizard-small-2x.bmp": small(2),
}.items():
    open(os.path.join(OUT, name), "wb").write(data)
    print("wrote", os.path.relpath(os.path.join(OUT, name), ROOT), len(data), "bytes")
