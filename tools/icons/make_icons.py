#!/usr/bin/env python3
"""Draw the project icons for Bug Courier, CC: Agent, Create: Seaworthy, Pirut Lib and Pirut Compat.

Each icon is a 32x32 pixel-art grid on a full-square background, the same style as the
Axis Mundi, Blood Feud and Chunks3 icons. The art sits centred with at least two cells of
margin, so the CurseForge and Modrinth round/square crops never clip it.

Outputs (nearest-neighbour, whole-number scales, so pixels stay crisp):
  <out>/<name>-128.png   in-mod logo (x4)
  <out>/<name>-400.png   CurseForge avatar (x12 = 384, padded with the background to 400)
  <out>/<name>-512.png   Modrinth icon (x16)

Usage: python3 tools/icons/make_icons.py <out-dir>
"""
import math
import sys
from pathlib import Path

from PIL import Image

N = 32


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


class Grid:
    def __init__(self, bg):
        self.bg = hexc(bg)
        self.img = Image.new("RGBA", (N, N), self.bg)
        self.px = self.img.load()

    def set(self, x, y, c):
        if 0 <= x < N and 0 <= y < N:
            self.px[x, y] = hexc(c) if isinstance(c, str) else c

    def rect(self, x0, y0, x1, y1, c):  # inclusive
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.set(x, y, c)

    def line(self, x0, y0, x1, y1, c):
        steps = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(steps + 1):
            t = i / steps if steps else 0
            self.set(round(x0 + (x1 - x0) * t), round(y0 + (y1 - y0) * t), c)

    def disc(self, cx, cy, r, c):
        for y in range(N):
            for x in range(N):
                if (x + 0.5 - cx) ** 2 + (y + 0.5 - cy) ** 2 <= r * r:
                    self.set(x, y, c)


def pirut_lib():
    # Gold plank "P" on dark brown, matching the old icon's colours, centred.
    g = Grid("#160c0a")
    gold, dark = "#d9a23f", "#9c6a22"
    # stem x 8..12, y 5..26; top and middle bars; rounded bowl side x 21..24
    g.rect(8, 5, 12, 26, gold)
    g.rect(8, 5, 22, 8, gold)
    g.rect(8, 15, 22, 18, gold)
    g.rect(21, 6, 23, 17, gold)
    g.rect(24, 8, 24, 15, dark)
    # plank lines
    for y in (8, 18, 22):
        for x in range(8, 24):
            if g.px[x, y] == hexc(gold):
                g.set(x, y, dark)
    return g


def pirut_compat():
    # The Pirut Lib "P" with a teal plug: the compat fixes that plug mods into each other.
    g = pirut_lib()
    teal, teal_dark, prong = "#4aa39a", "#2c6e67", "#d3d7da"
    g.rect(18, 19, 26, 24, teal)
    g.rect(18, 24, 26, 24, teal_dark)
    g.rect(26, 19, 26, 24, teal_dark)
    g.rect(21, 17, 23, 18, teal)
    g.rect(19, 25, 20, 27, prong)
    g.rect(24, 25, 25, 27, prong)
    return g


def bug_courier():
    # Sealed envelope with a wax seal on dusk purple.
    g = Grid("#272138")
    paper, shade, edge, fold = "#f0c9a0", "#ddb084", "#7a5440", "#9b6f52"
    x0, x1, y0, y1 = 4, 27, 8, 24
    g.rect(x0, y0, x1, y1, paper)
    # outline
    g.rect(x0, y0, x1, y0, edge)
    g.rect(x0, y1, x1, y1, edge)
    g.rect(x0, y0, x0, y1, edge)
    g.rect(x1, y0, x1, y1, edge)
    # lower flaps: faint shading lines from bottom corners to the middle
    g.line(x0 + 1, y1 - 1, 13, 17, shade)
    g.line(x1 - 1, y1 - 1, 18, 17, shade)
    # top flap V
    g.line(x0 + 1, y0 + 1, 15, 17, fold)
    g.line(x1 - 1, y0 + 1, 16, 17, fold)
    # wax seal
    g.disc(16, 17.5, 4.5, "#7a2640")
    g.disc(16, 17.5, 3.6, "#a8405a")
    g.set(14, 16, "#cf6b86")
    g.set(15, 15, "#cf6b86")
    g.set(15, 16, "#c25672")
    return g


def seaworthy():
    # Sailing boat on the water, deep teal.
    g = Grid("#123845")
    sail, sail_shade = "#ecdcae", "#cdb98a"
    hull, hull_dark = "#c99a5b", "#8f6431"
    mast = "#6b4a2a"
    # mast
    g.rect(15, 4, 15, 21, mast)
    # pennant
    g.rect(16, 4, 18, 4, "#d9553f")
    g.rect(16, 5, 17, 5, "#d9553f")
    # main sail: right-angle triangle right of the mast
    top, bottom = 6, 19
    for y in range(top, bottom + 1):
        w = round((y - top + 1) * 10 / (bottom - top + 1))
        g.rect(16, y, 16 + w - 1, y, sail)
        if w > 1:
            g.set(16 + w - 1, y, sail_shade)
    # jib: smaller triangle left of the mast
    top, bottom = 9, 19
    for y in range(top, bottom + 1):
        w = round((y - top + 1) * 7 / (bottom - top + 1))
        g.rect(15 - w, y, 14, y, sail)
        if w > 1:
            g.set(15 - w, y, sail_shade)
    # hull
    g.rect(5, 21, 27, 22, hull)
    g.rect(7, 23, 25, 23, hull)
    g.rect(9, 24, 23, 24, hull_dark)
    g.rect(5, 21, 27, 21, "#e3b778")
    # water
    g.rect(0, 25, 31, 31, "#1b5466")
    for x in range(0, 32):
        if x % 6 in (0, 1, 2):
            g.set(x, 26 + (x // 6) % 2, "#2d7a8a")
    for x in range(3, 32, 7):
        g.set(x, 29, "#2d7a8a")
        g.set(x + 1, 29, "#2d7a8a")
    return g


def cc_agent(src):
    # Keep the existing computer art (128 px, 4 px cells) and put it on a dark tile.
    art = Image.open(src).convert("RGBA").resize((N, N), Image.NEAREST)
    g = Grid("#1a1d26")
    g.img.alpha_composite(art)
    return g


def export(g, name, out):
    out.mkdir(parents=True, exist_ok=True)
    g.img.resize((128, 128), Image.NEAREST).save(out / f"{name}-128.png", optimize=True)
    g.img.resize((512, 512), Image.NEAREST).save(out / f"{name}-512.png", optimize=True)
    cf = Image.new("RGBA", (400, 400), g.bg)
    cf.paste(g.img.resize((384, 384), Image.NEAREST), (8, 8))
    cf.save(out / f"{name}-400.png", optimize=True)


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "build/icons")
    root = Path(__file__).resolve().parents[2]
    export(pirut_lib(), "pirutlib", out)
    export(pirut_compat(), "pirutcompat", out)
    export(bug_courier(), "bugcourier", out)
    export(seaworthy(), "seaworthy", out)
    export(cc_agent(root / "tools/icons/ccagent-art.png"), "ccagent", out)


if __name__ == "__main__":
    main()
