#!/usr/bin/env python3
"""Self-checks for the Axis Mundi kit. Run after build.py:  python3 checks.py
- every text pair used in the guide and templates is allowed by spec §4 (and meets WCAG 2.x)
- symbol-16 is the spec map verbatim; symbol-32 follows the §5 rules
- symbol PNGs are exact integer nearest-neighbour scales of the maps
- size limits and exact pixel sizes of exports
"""
import json
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from build import PAL, LET, derive32  # noqa: E402
from guide import PAIR_TABLE, ratio  # noqa: E402

SPEC16 = """.KKKKKKKKKKKKKK.
KPPPPPBBBBPPPPPK
KPPBPPPBBPPPPPPK
KPPPPPPBBPEEEPPK
KVPVPVPBBPVPVPVK
KGGGGGGBBGGGGGGK
KGGGGGGBBGGGGGGK
KSSSSSSBBSSSSSSK
KSSSSSSBBSSSSSSK
KDDDDDDBBDDDDDDK
KDNDNDNBBNDNDNDK
KNNNNNNBBNNNNNNK
KNNLNNNBBNNNNNNK
KNNNNNNBBNNLLNNK
KNNNNNBBBBNNNNNK
.KKKKKKKKKKKKKK.
"""

fails = []


def check(ok, msg):
    print(("ok   " if ok else "FAIL ") + msg)
    if not ok:
        fails.append(msg)


# 1. text pairs
allowed = {}
for bg, normal, large in PAIR_TABLE:
    for fg in normal:
        allowed[(fg, bg)] = "normal"
    for fg in large:
        allowed[(fg, bg)] = "large"
for p in json.loads((ROOT / "checks" / "text-pairs.json").read_text()):
    fg, bg, large = p["fg"], p["bg"], p["large"]
    kind = allowed.get((fg, bg))
    r = ratio(PAL[fg], PAL[bg])
    ok = kind == "normal" or (kind == "large" and large)
    ok = ok and r >= (3.0 if large else 4.5)
    check(ok, f"pair {fg} on {bg} ({'large' if large else 'normal'}) {r:.2f}:1 used in {', '.join(p['used_in'])}")

# 2. maps
EXP = ROOT / "export" / "marks"
m16 = (EXP / "symbol-16.txt").read_text()
check(m16 == SPEC16, "symbol-16.txt matches spec §5 verbatim")
g16 = [list(r) for r in SPEC16.split()]
g32 = [list(r) for r in (EXP / "symbol-32.txt").read_text().split()]
check(g32 == derive32(g16), "symbol-32.txt is derive32(symbol-16)")
check(len(g32) == 32 and all(len(r) == 32 for r in g32), "symbol-32 is 32x32")
flat = [(r, c, k) for r, row in enumerate(g32) for c, k in enumerate(row)]
check(sum(k == "L" for _, _, k in flat) == 3, "32 map: exactly 3 lava pixels")
check(sum(k == "B" and not 12 <= c <= 19 for _, c, k in flat) == 3, "32 map: 3 single-pixel bone stars")
check(sorted((r, c) for r, c, k in flat if k == "E") == [(r, c) for r in (6, 7) for c in range(21, 26)], "32 map: one 5x2 islet")
check(all(g32[r][c] == "." for r, c in [(0, 0), (0, 1), (1, 0), (1, 1), (0, 31), (31, 0), (31, 31), (30, 30)]), "32 map: transparent 2x2 corners")
check(all(g32[r][c] == "B" for r in range(2, 30) for c in range(14, 18)), "32 map: 4-px spine cols 14-17")
check(all(g32[r][13] == "K" and g32[r][18] == "K" for r in range(4, 28)), "32 map: ink spine outline cols 13, 18 rows 4-27")
check(all(g32[r][c] == "B" for r in (2, 3, 28, 29) for c in range(12, 20)), "32 map: 8x2 caps")
check(all(g32[22][c] == "C" for c in range(2, 30) if not 13 <= c <= 18), "32 map: blackstone seam row 22")


def rgba(k):
    c = LET[k]
    return (int(c[1:3], 16), int(c[3:5], 16), int(c[5:7], 16), 255)


def matches(png, g, s):
    im = Image.open(png).convert("RGBA")
    n = len(g)
    if im.size != (n * s, n * s):
        return False
    px = im.load()
    for y in range(n * s):
        for x in range(n * s):
            k = g[y // s][x // s]
            want = (0, 0, 0, 0) if k == "." else rgba(k)
            got = px[x, y]
            if (want[3] == 0 and got[3] != 0) or (want[3] and got != want):
                return False
    return True


for px, g, s in [(16, g16, 1), (32, g16, 2), (64, g32, 2), (128, g32, 4), (256, g32, 8), (512, g32, 16), (1024, g32, 32)]:
    check(matches(EXP / f"symbol-{px}.png", g, s), f"symbol-{px}.png is the {len(g)} map at x{s}, nearest-neighbour")
ING = ROOT / "export" / "ingame"
check(matches(ING / "fabric/assets/axismundi/icon.png", g32, 4), "Fabric icon.png is the 32 map x4 (128 px)")
check(matches(ING / "advancements/root.png", g16, 1), "advancement root is the 16 map")
check(matches(ROOT / "export/repo/icon-512.png", g32, 16), "icon-512.png is the 32 map x16")

# 3. sizes
R = ROOT / "export"
sizes = {
    "repo/icon-512.png": (512, 512), "repo/readme-header.png": (1200, 400), "repo/hero-3x1.png": (3840, 1280),
    "repo/hero-16x9.png": (1920, 1080), "repo/social-preview.png": (1280, 640), "repo/curseforge-avatar-400.png": (400, 400),
    "video/title-card.png": (1920, 1080), "video/lower-third.png": (1920, 1080),
    "video/thumbnail-example-nether-breach.png": (1280, 720), "video/thumbnail-example-end-ascent.png": (1280, 720),
    "ingame/neoforge/axismundi_logo.png": (512, 128), "ingame/advancements/tab_background.png": (16, 16),
}
for n in ("nether", "overworld", "end"):
    sizes[f"video/layer-card-{n}.png"] = (1920, 1080)
for n in ("nether", "overworld", "end", "features", "compatibility"):
    sizes[f"repo/dividers/divider-{n}.png"] = (1200, 80)
for n in ("through_the_floor", "above_the_clouds", "dragon_overhead", "root"):
    sizes[f"ingame/advancements/{n}.png"] = (16, 16)
for k, v in sizes.items():
    check(Image.open(R / k).size == v, f"{k} is {v[0]}x{v[1]}")
for kind in ("horizontal", "stacked"):
    for t in ("dark", "light", "mono-bone", "mono-ink"):
        check(Image.open(R / f"marks/lockup-{kind}-{t}.png").size[0] == 2000, f"lockup-{kind}-{t}.png is 2000 px wide")
lt = Image.open(R / "video/lower-third.png").convert("RGBA")
bbox = lt.getbbox()
check(bbox and bbox[0] >= 96 and bbox[2] <= 900 and bbox[1] >= 860 and bbox[3] <= 990, f"lower third inside x 96-900, y 860-990 (bbox {bbox})")
check(lt.getpixel((0, 0))[3] == 0, "lower third is transparent")
icon = (R / "repo/icon-512.png").stat().st_size
check(icon < 256 * 1024, f"icon-512.png {icon} B < 256 KiB")
soc = (R / "repo/social-preview.png").stat().st_size
check(soc < 1024 * 1024, f"social-preview.png {soc} B < 1 MB")
for t in ("nether-breach", "end-ascent"):
    im = Image.open(R / f"video/thumbnail-example-{t}.png").convert("RGB")
    corner = {im.getpixel((x, y)) for x in range(1080, 1280, 4) for y in range(660, 720, 4)}
    check(corner == {(0x12, 0x0E, 0x1F)}, f"thumbnail {t}: bottom-right 200x60 kept clear")

print(f"\n{len(fails)} failure(s)")
sys.exit(1 if fails else 0)
