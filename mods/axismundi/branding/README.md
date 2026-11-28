# Axis Mundi branding kit

Direction "Core Sample": a cutaway of one world column, the End on top, the Overworld in the middle, the Nether at
the bottom, and a bone axis line through all three. The full rules are in [`brand-guide.html`](brand-guide.html)
(open it in a browser; it works offline). Copy lives in [`copy.md`](copy.md).

## Art policy (summary)

- **Off-Modrinth only.** This kit is for GitHub (README, releases, social preview), YouTube (thumbnails, trailer
  cards), the in-game files inside the jar, and the brand guide. It never goes on a Modrinth project page: Modrinth
  Content Rules §6.2 bans images "created or derived from generative AI output", and counts LLMs as generative AI.
  A Modrinth listing uses raw, unedited in-game screenshots or art JR draws himself, drawn independently of this
  kit (not a trace, recolour or copy of anything in it), plus the §6.1 disclosure.
- **CurseForge** allows it, with a visible "illustration, not a screenshot" note on gallery art. See `copy.md`.
- **No raster image generators and no AI image APIs.** Everything here is a hand-written pixel map, an SVG written
  by a script, or a render of those. `build.py` makes every export from source.

## Rebuild

```sh
python3 -m venv .venv && .venv/bin/pip install pillow fonttools brotli resvg_py
.venv/bin/python build.py     # about 90 s; regenerates export/, checks/ and brand-guide.html
.venv/bin/python checks.py    # text pairs vs the spec table, symbol maps, sizes, size limits
```

Tested with Python 3.9, Pillow 11.3.0, fontTools 4.60.2, brotli 1.2.1, resvg_py 0.3.2. Two clean runs give
byte-identical files. Every word in the SVG exports is converted to outlines, so they render the same everywhere.

## Sources

| Path | What it is |
|---|---|
| `src/symbol-16.txt` | The 16×16 symbol map, verbatim from the spec. One letter per pixel, `.` is transparent. |
| `src/adv-*.txt` | 16×16 advancement item maps. `.` is filled with the background texture by `build.py`. |
| `build.py` | Derives the 32×32 map, draws the world column (scene rules and sprite maps), lays out every export. |
| `guide.py` | Text and layout of `brand-guide.html`. |
| `checks.py` | Self-checks (see Rebuild). |
| `fonts/` | Jersey 15, Inter and JetBrains Mono from google/fonts at a pinned commit, with their `OFL.txt`. |

## Exports

### `export/marks/`

| File | Use |
|---|---|
| `symbol-16.txt`, `symbol-32.txt` | The pixel maps. The 32 map is the 16 map doubled, with detail recoloured inside it (spec §5). |
| `symbol.svg`, `symbol-mono.svg` | The symbol from the 32 map (crisp edges), and a one-colour version. |
| `symbol-16.png`, `symbol-32.png` | From the 16 map at ×1 and ×2. Favicons, small avatars. |
| `symbol-64.png` … `symbol-1024.png` | From the 32 map at ×2 to ×32. |
| `wordmark.svg`, `wordmark-bone.svg` | AXIS MUNDI outlined, in ink and in bone. |
| `lockup-{horizontal,stacked}-{dark,light,mono-bone,mono-ink}.{svg,png}` | Lockups with clear space. PNGs are 2000 px wide; symbol 128 px in the horizontal, 256 px in the stacked. Mono versions are transparent. |

### `export/repo/` (GitHub; never Modrinth)

| File | Use |
|---|---|
| `icon-512.png` | Repo and release icon (32 map ×16). |
| `curseforge-avatar-400.png` | CurseForge avatar, which must be 400×400: the symbol at 384 px (×12) on void. |
| `readme-header.{svg,png}` | 1200×400 README header, with the descriptor. |
| `dividers/divider-*.{svg,png}` | 1200×80 README section dividers. Headings and alt text are in `copy.md`. |
| `hero-3x1.{svg,png}` | 3840×1280 hero: the column on the right 60 %, wordmark and descriptor on the left. |
| `hero-16x9.{svg,png}` | 1920×1080 hero, its own composition: the column centred, wordmark in the sky above. |
| `social-preview.{svg,png}` | 1280×640 GitHub social preview, with the descriptor. |

### `export/video/` (YouTube)

| File | Use |
|---|---|
| `thumbnail-template.svg` | 1280×720, layered: background, cutaway strip (left third), 3-word hook (live text in Jersey 15; install the font), Y-chip, and a guides layer marking the hook zone and the bottom-right 200×60 that YouTube covers. Hide the guides before export. |
| `thumbnail-example-{nether-breach,end-ascent}.{svg,png}` | The two filled examples. |
| `title-card.{svg,png}` | 1920×1080 trailer title card, with the descriptor. |
| `layer-card-{nether,overworld,end}.{svg,png}` | 1920×1080 layer cards. |
| `lower-third.{svg,png}` | 1920×1080 transparent name bar inside x 96–900, y 860–990. |

### `export/ingame/` (wired into the jar by the mod's release PR)

| File | Goes to |
|---|---|
| `fabric/assets/axismundi/icon.png` | Fabric `assets/axismundi/icon.png` (128×128, the 32 map ×4), named in `fabric.mod.json` `icon`. |
| `neoforge/axismundi_logo.png` | NeoForge `logoFile="axismundi_logo.png"` in `neoforge.mods.toml`, with `logoBlur=false`. 512×128, horizontal lockup on void. |
| `advancements/root.png` | Root advancement item texture (the 16 map). |
| `advancements/through_the_floor.png` | A pickaxe over netherrack. |
| `advancements/above_the_clouds.png` | A feather over end stone. |
| `advancements/dragon_overhead.png` | The dragon egg over grass. |
| `advancements/tab_background.png` | Advancement tab background: a 16×16 tile of mottled deepslate and blackstone, seamless, no gradient. |

### `checks/`

`contact-sheet.png` (symbol at 16, 32 and 64 px at native size on void, bone and white) and a ×4 copy,
`advancements@8x.png`, `tab-background-tiled@8x.png`, and `text-pairs.json` (every text colour pair the kit uses,
read by `checks.py`).

## Decisions where the spec was silent

- **The 32 map's End and Nether detail** replaces, rather than adds to, the doubled star, islet and lava of the 16
  map: the result has exactly 3 single-pixel stars, one 5×2 islet and 3 lava pixels, as §5 lists them.
- **One-colour symbol:** the outline ring, spine and caps, stars, islet, lava pixels and the seam dither, in one
  colour; the band fills drop out.
- **Lockup PNGs** are 2000 px wide, centred. The horizontal one uses the 128 px symbol (the 256 px one would leave
  less than the 0.5 × symbol clear space inside 2000 px); the stacked one uses 256 px. `checks.py` measures the
  clear space on every lockup PNG. The SVGs stay at 256 px and scale freely.
- **Key art** is generated by `build.py` as flat SVG (crisp-edged cells, outlined text), not drawn by hand: a
  scripted render, which spec §1 allows. Y-ticks sit at their true heights from the layer table. Scene colours
  are palette tokens plus two tints of them (nether haze, end-stone underside).
- **The thumbnail template** keeps live, editable text (Jersey 15); the filled examples are outlined.
- **The lower third** reads "JR Bussard / making Axis Mundi"; edit `build.py` to change it.
- **CurseForge avatar** (400×400) is extra: CurseForge requires that size.
