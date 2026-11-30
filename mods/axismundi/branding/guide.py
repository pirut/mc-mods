"""brand-guide.html: page text and layout. Called by build.py; every colour pair it uses is registered."""
import base64
import html as H

GOOGLE_FONTS_COMMIT = "5026800714d07231937d92eb4cceabf06e05d74e"

TOKENS = [
    ("--am-void", "void", "Primary dark background, End void"),
    ("--am-chip", "chip", "Raised surface, Y-chip fill, blackstone"),
    ("--am-deepslate", "deepslate", "Neutral dark, borders, the Y-chip stroke"),
    ("--am-stone", "stone", "Icon stone (not for text)"),
    ("--am-bone", "bone", "Light text, spine, light background"),
    ("--am-muted", "muted", "Secondary text on dark"),
    ("--am-endstone", "endstone", "End stone"),
    ("--am-chorus", "chorus", "End accent"),
    ("--am-grass", "grass", "Overworld accent"),
    ("--am-netherrack", "netherrack", "Nether fill in art (not for text on dark)"),
    ("--am-nether-text", "nether-text", "Nether accent text on void"),
    ("--am-lava", "lava", "The single CTA/accent"),
    ("--am-ink", "ink", "Outline on light backgrounds; text on lava"),
    ("--am-light-grass", "light-grass", "Grass text accent, bone background only"),
    ("--am-light-chorus", "light-chorus", "Chorus text accent, bone background only"),
    ("--am-light-lava", "light-lava", "Lava text accent, bone background only"),
    ("--am-light-nether", "light-nether", "Nether text accent, bone background only"),
]

PAIR_TABLE = [
    ("void", ["bone", "endstone", "muted", "lava", "grass", "nether-text", "chorus"], []),
    ("chip", ["bone", "endstone", "muted", "lava", "grass"], ["chorus", "nether-text"]),
    ("deepslate", ["bone", "endstone", "muted"], ["lava", "grass", "nether-text"]),
    ("lava", ["void", "ink"], []),
    ("bone", ["void", "deepslate", "light-grass", "light-chorus", "light-lava", "light-nether"], []),
]


def lum(hx):
    def ch(v):
        v /= 255
        return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4
    r, g, b = (int(hx[i:i + 2], 16) for i in (1, 3, 5))
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)


def ratio(a, b):
    la, lb = sorted((lum(a), lum(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def svg_uri(svg):
    return "data:image/svg+xml;base64," + base64.b64encode(svg.encode()).decode()


def guide_html(PAL, LET, m16, m32, pair, b64png, EXP, map_text, wordmark, wordmark_width, lockup, ychip,
               DESCRIPTOR, TAGLINE, svg_doc, pix_rects, mono32, FONTS):
    # Register every text pair this page uses (checked against spec §4 by checks.py).
    G = "brand-guide"
    for fg in ("bone", "muted", "endstone", "lava", "chorus", "grass", "nether-text"):
        pair(fg, "void", G)
    for fg in ("bone", "muted", "endstone"):
        pair(fg, "chip", G)
    pair("void", "lava", G)
    pair("grass", "chip", G + " do heading")
    pair("nether-text", "chip", G + " don't heading (19 px bold)", True)
    for fg in ("void", "deepslate", "light-grass", "light-chorus", "light-lava", "light-nether"):
        pair(fg, "bone", G)
    for bg, normal, large in PAIR_TABLE:          # the live specimen table
        for fg in normal:
            pair(fg, bg, G + " pairs table")
        for fg in large:
            pair(fg, bg, G + " pairs table (large)", True)

    css_vars = "\n".join(f"  {t}: {PAL[k]};" for t, k, _ in TOKENS)
    m = lambda p: b64png(EXP / "marks" / p)

    def tile(bg, label):
        imgs = "".join(
            f'<figure><img src="{m(f"symbol-{px}.png")}" width="{px}" height="{px}" alt="Axis Mundi symbol at {px} px">'
            f"<figcaption>{px}</figcaption></figure>" for px in (16, 32, 64, 128))
        return f'<div class="tile" style="background:{bg}"><span class="tl">{label}</span>{imgs}</div>'

    def lk(kind, theme, bg, cls=""):
        body, w, h, _bg = lockup(kind, 256, theme, m32, m16)
        svg = svg_doc(w, h, body, _bg)
        st = "" if cls else f' style="background:{bg}"'
        return f'<div class="lk {cls}"{st}><img src="{svg_uri(svg)}" alt="{kind} lockup, {theme}"><span>{kind} · {theme}</span></div>'

    # clear-space diagram
    body, w, h, _ = lockup("horizontal", 64, "dark", m32, m16)
    cl = 32
    diag = svg_doc(w, h, body + f'<rect x="{cl}" y="{cl}" width="{w - 2 * cl}" height="{h - 2 * cl}" fill="none" '
                   f'stroke="{PAL["lava"]}" stroke-dasharray="4 3"/><rect x="0.5" y="0.5" width="{w - 1}" height="{h - 1}" '
                   f'fill="none" stroke="{PAL["muted"]}" stroke-dasharray="2 3"/>', PAL["void"])

    swatches = "".join(
        f'<div class="sw"><div class="chipc" style="background:{PAL[k]}"></div><code>{t}</code><b>{PAL[k]}</b><span>{H.escape(role)}</span></div>'
        for t, k, role in TOKENS)

    rows = []
    for bg, normal, large in PAIR_TABLE:
        cells = "".join(f'<span class="sp" style="color:{PAL[fg]}">{fg} {ratio(PAL[fg], PAL[bg]):.1f}</span>' for fg in normal)
        # the empty-cell dash is text too: void on lava and on bone, bone on the other (dark) backgrounds
        dash_fg = "void" if bg in ("lava", "bone") else "bone"
        lcells = "".join(f'<span class="sp lg" style="color:{PAL[fg]}">{fg} {ratio(PAL[fg], PAL[bg]):.1f}</span>' for fg in large)
        if not large:
            lcells = f'<span class="sp dash" style="color:{PAL[dash_fg]}">—</span>'
            pair(dash_fg, bg, G + " pairs table (empty-cell dash)")
        rows.append(f'<tr><th>{bg}<br><code>{PAL[bg]}</code></th><td style="background:{PAL[bg]}">{cells}</td>'
                    f'<td style="background:{PAL[bg]}">{lcells}</td></tr>')
    pairs_table = "".join(rows)

    chips = "".join(
        f'<span class="ychip"><i style="background:var(--am-{d})"></i>Y {v}</span>'
        for v, d in (("−300", "lava"), ("−180", "lava"), ("64", "grass"), ("480", "chorus"), ("700", "chorus")))

    hero = b64png(EXP / "repo" / "hero-3x1.png")
    hero169 = b64png(EXP / "repo" / "hero-16x9.png")
    sym64 = m("symbol-64.png")
    mono = svg_uri(svg_doc(32, 32, pix_rects(mono32(m32), 0, 0, 1, {**LET, "X": PAL["bone"]})))
    wm_bone = svg_uri(svg_doc(round(wordmark_width(60)) + 1, 60, wordmark(0, 60, 60, PAL["bone"])[0]))

    return f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Axis Mundi brand guide</title>
<style>/*FONTS*/
:root {{
{css_vars}
}}
*{{box-sizing:border-box}}
body{{margin:0;background:var(--am-void);color:var(--am-bone);font:400 16px/1.55 Inter,system-ui,sans-serif}}
main{{max-width:1080px;margin:0 auto;padding:48px 24px 96px}}
h1,h2,h3{{font-weight:700;line-height:1.2}}
h2{{font-size:28px;margin:72px 0 12px;padding-top:16px;border-top:1px solid var(--am-deepslate)}}
h3{{font-size:19px;margin:28px 0 8px}}
p,li{{max-width:72ch}}
.muted{{color:var(--am-muted)}}
code,pre,.mono{{font-family:"JetBrains Mono",ui-monospace,monospace;font-weight:500}}
code{{color:var(--am-endstone)}}
pre{{background:var(--am-chip);color:var(--am-endstone);padding:16px;border-radius:2px;border:1px solid var(--am-deepslate);overflow:auto;line-height:1.2;font-size:14px}}
.display{{font-family:"Jersey 15";font-weight:400}}
.hero img{{width:100%;height:auto;display:block;border:1px solid var(--am-deepslate)}}
.lead{{font-size:22px;font-weight:600}}
.grid{{display:grid;gap:16px}}
.g3{{grid-template-columns:repeat(auto-fit,minmax(300px,1fr))}}
.g2{{grid-template-columns:repeat(auto-fit,minmax(420px,1fr))}}
.tile{{display:flex;align-items:flex-end;gap:20px;padding:20px;border:1px solid var(--am-deepslate);position:relative;min-height:190px}}
.tile .tl{{position:absolute;top:8px;left:10px;font:500 12px "JetBrains Mono";background:var(--am-chip);color:var(--am-bone);padding:2px 6px;border-radius:2px}}
.tile figure{{margin:0;text-align:center}}
.tile img,.px{{image-rendering:pixelated;image-rendering:crisp-edges;display:block}}
.tile figcaption{{font:500 11px "JetBrains Mono";background:var(--am-chip);color:var(--am-muted);margin-top:6px;padding:0 4px;border-radius:2px}}
.lk{{border:1px solid var(--am-deepslate);padding:12px;position:relative}}
.lk img{{width:100%;height:auto;display:block}}
.lk span{{font:500 12px "JetBrains Mono";background:var(--am-chip);color:var(--am-bone);padding:2px 6px;border-radius:2px;position:absolute;left:8px;bottom:8px}}
.lk.checker{{background-color:#fff;background-image:linear-gradient(45deg,#ddd 25%,transparent 25%,transparent 75%,#ddd 75%),linear-gradient(45deg,#ddd 25%,transparent 25%,transparent 75%,#ddd 75%);background-size:16px 16px;background-position:0 0,8px 8px}}
.sw{{background:var(--am-chip);border:1px solid var(--am-deepslate);border-radius:2px;padding:10px;display:grid;grid-template-columns:44px 1fr;gap:2px 12px;align-items:center}}
.sw .chipc{{width:44px;height:44px;grid-row:span 3;border:1px solid var(--am-deepslate)}}
.sw b{{font:700 13px "JetBrains Mono";color:var(--am-bone)}}
.sw span{{font-size:13px;color:var(--am-muted)}}
table{{border-collapse:collapse;width:100%}}
th,td{{border:1px solid var(--am-deepslate);padding:10px;text-align:left;vertical-align:top}}
th{{background:var(--am-chip);color:var(--am-bone)}}
th code{{font-size:12px}}
.sp{{display:inline-block;margin:2px 12px 2px 0;font-weight:600;font-size:15px}}
.sp.lg{{font-size:24px;font-weight:700}}
.ychip{{display:inline-flex;align-items:center;gap:7px;font:700 16px "JetBrains Mono";color:var(--am-bone);background:var(--am-chip);border:1px solid var(--am-deepslate);border-radius:2px;padding:4px 10px;margin:0 10px 10px 0}}
.ychip i{{width:6px;height:6px;border-radius:50%;display:inline-block}}
.light{{background:var(--am-bone);color:var(--am-void);padding:24px;border-radius:2px}}
.light h3{{margin-top:0}}
.light .a1{{color:var(--am-light-grass)}} .light .a2{{color:var(--am-light-chorus)}} .light .a3{{color:var(--am-light-lava)}} .light .a4{{color:var(--am-light-nether)}} .light .ds{{color:var(--am-deepslate)}}
.cta{{display:inline-block;background:var(--am-lava);color:var(--am-void);font-weight:700;padding:10px 18px;border-radius:2px;text-decoration:none}}
.do,.dont{{background:var(--am-chip);border:1px solid var(--am-deepslate);border-radius:2px;padding:16px}}
.do h3{{color:var(--am-grass);margin-top:0}} .dont h3{{color:var(--am-nether-text);margin-top:0}}
.ex{{display:flex;gap:20px;align-items:center;flex-wrap:wrap;margin:10px 0}}
.ex figure{{margin:0;font-size:13px;color:var(--am-muted);max-width:150px}}
.ex .frame{{width:96px;height:96px;display:flex;align-items:center;justify-content:center;background:var(--am-void);border:1px solid var(--am-deepslate)}}
.ex.big .frame{{width:auto;padding:8px 12px}}
.policy{{border-left:4px solid var(--am-lava);background:var(--am-chip);padding:16px 20px;border-radius:2px}}
.policy li,.policy p{{color:var(--am-bone)}}
footer{{margin-top:72px;border-top:1px solid var(--am-deepslate);padding-top:20px;font-size:13px;color:var(--am-muted)}}
footer pre{{white-space:pre-wrap;font-size:11px;color:var(--am-muted);max-height:220px}}
.nether{{color:var(--am-nether-text)}} .end{{color:var(--am-chorus)}} .ow{{color:var(--am-grass)}} .lava{{color:var(--am-lava)}}
</style></head>
<body><main>
<header>
<img src="{wm_bone}" alt="AXIS MUNDI" style="height:60px;width:auto;display:block;margin-bottom:18px">
<p class="lead">{DESCRIPTOR}</p>
<p class="muted">{TAGLINE} · Brand guide for the mod <code>axismundi</code>, direction "Core Sample".</p>
</header>
<div class="hero"><img src="{hero}" alt="Hero art: a cutaway of one world column, the End on top, the Overworld in the middle, the Nether at the bottom, with a bone axis line and Y readouts."></div>

<h2>Art policy</h2>
<div class="policy">
<ul>
<li>This kit is for off-Modrinth use only: GitHub (README, releases, social preview), YouTube (thumbnails, trailer cards), the in-game files inside the jar, and this guide.</li>
<li><b>Never upload any of it to a Modrinth project page.</b> Modrinth Content Rules §6.2 bans images "created or derived from generative AI output", and Modrinth counts LLMs as generative AI. A Modrinth listing uses only raw, unedited in-game screenshots or art JR draws himself, plus the §6.1 "Contains AI-generated content" disclosure.</li>
<li>No raster image generators and no AI image APIs. Everything is hand-written SVG, a pixel map, or a scripted render (<code>build.py</code>).</li>
<li>CurseForge does not ban AI-made images; it asks for a visible disclaimer on AI-modified showcase images that could misrepresent the mod. See <code>copy.md</code>.</li>
<li>Art for a Modrinth page must be drawn independently of this kit: it is not a trace, recolour, crop or reference-copy of anything here, and it is made without a generative tool.</li>
<li>Text and illustrations never claim a portal or dragon behaviour that is not shipped.</li>
</ul></div>

<h2>Symbol</h2>
<p>A core sample of one world column: the End (purple) on top, the Overworld (green, grey) in the middle, the Nether (red) at the bottom, and a bone axis through all three. At 16 px it must read as purple / green+grey / red with a light spine.</p>
<p class="muted">Export at integer nearest-neighbour scale only. 16 and 32 px come from the 16 map; 64 px and up come from the 32 map (×2, ×4, ×8, ×16, ×32).</p>
<div class="grid g3">{tile(PAL["void"], "void #120E1F")}{tile(PAL["bone"], "bone #F2EFE6")}{tile("#FFFFFF", "white")}</div>
<div class="grid g2">
<div><h3>16 × 16 map (master for 16 and 32 px)</h3><pre>{map_text(m16)}</pre></div>
<div><h3>32 × 32 map (master for 64 px and up)</h3><pre style="font-size:10px;line-height:1.1">{map_text(m32)}</pre></div>
</div>
<p class="muted"><code>K</code> ink · <code>P</code> chorus · <code>V</code> void · <code>B</code> bone · <code>E</code> endstone · <code>G</code> grass · <code>S</code> stone · <code>D</code> deepslate · <code>N</code> netherrack · <code>L</code> lava · <code>C</code> chip (blackstone, 32 map only) · <code>.</code> transparent</p>
<p>One-colour version: the outline ring, spine, stars, islet, lava pixels and seam dither in a single colour. <img class="px" src="{mono}" width="64" height="64" alt="one-colour symbol in bone" style="display:inline-block;vertical-align:middle;margin-left:8px"></p>

<h2>Wordmark and lockups</h2>
<p><code>AXIS MUNDI</code> in Jersey 15, all caps, outlined from the pinned font file, tracked +1 font-pixel. The <code>I</code> of AXIS is the spine glyph: a bar with caps, in the symbol's 32-px proportions. No drop shadow, ever. Bone on dark, ink on light, plus a one-colour version of each.</p>
<p class="muted">Horizontal: symbol left, cap height = symbol height ÷ 1.4, gap 0.5 cap height. Stacked: symbol centred above, gap 0.5 cap height. In PNG exports the symbol is exactly 16, 32, 64, 128 or 256 px tall.</p>
<div class="grid g2">{lk("horizontal", "dark", PAL["void"])}{lk("horizontal", "light", PAL["bone"])}{lk("horizontal", "mono-bone", PAL["void"])}{lk("horizontal", "mono-ink", "transparent", "checker")}
{lk("stacked", "dark", PAL["void"])}{lk("stacked", "light", PAL["bone"])}</div>

<h2>Clear space and minimum sizes</h2>
<p>Keep 0.5 × the symbol width clear on every side (dashed lava box: the mark; outer dotted box: the clear space).</p>
<p><img src="{svg_uri(diag)}" alt="clear-space diagram" style="max-width:100%;height:auto"></p>
<table><tr><th>Mark</th><th>Minimum</th></tr>
<tr><td>Symbol</td><td>16 px</td></tr><tr><td>Wordmark</td><td>80 px wide</td></tr>
<tr><td>Horizontal lockup</td><td>symbol at 32 px, about 150 px wide</td></tr><tr><td>Stacked lockup</td><td>96 px wide, symbol at 32 px</td></tr></table>
<p class="muted">The symbol and wordmark may stand alone in avatars, favicons, the in-game mod list and placements under 400 px wide. Everywhere else listed in spec §2, the descriptor goes with them.</p>

<h2>Palette</h2>
<div class="grid g3">{swatches}</div>
<h3>As CSS custom properties</h3>
<pre>:root {{
{css_vars}
}}</pre>

<h2>Allowed text pairs</h2>
<p>Normal text needs at least 4.5:1. Anything not listed is decorative only. Ratios below are computed live from the hex values (WCAG 2.x).</p>
<table><tr><th>Background</th><th>Normal text</th><th>Large text only (≥24 px, or ≥19 px bold)</th></tr>{pairs_table}</table>
<p>On a lava CTA use void or ink text, never bone: <a class="cta" href="#">Download</a></p>
<div class="light"><h3>On bone</h3><p>Body text in void. Secondary text in <span class="ds">deepslate</span>. Accents: <span class="a1">grass</span>, <span class="a2">chorus</span>, <span class="a3">lava</span>, <span class="a4">nether</span>. The dark-mode accents never go on bone.</p></div>
<p class="muted">Captions and Y-ticks over illustrations always sit on an opaque chip backing.</p>

<h2>Type</h2>
<p>All three families are SIL OFL 1.1, from google/fonts at commit <code>{GOOGLE_FONTS_COMMIT}</code>.</p>
<div class="grid g3">
<div><p class="display" style="font-size:56px;margin:0">AXIS MUNDI</p><p class="muted">Jersey 15 Regular. Display and wordmark only.</p></div>
<div><p style="font-size:28px;font-weight:700;margin:0">Dig through deepslate</p><p style="font-size:20px;font-weight:600;margin:0">into the real Nether</p><p style="margin:0">Inter 400 for body, 600 and 700 for headings.</p></div>
<div><p class="mono" style="font-size:22px;font-weight:700;margin:0">Y −180</p><p class="mono" style="margin:0">X 0 · Z 0 · Y 689</p><p class="muted">JetBrains Mono 500/700 for Y readouts, coordinates and code.</p></div>
</div>

<h2>Y-readout chip</h2>
<p><code>Y &lt;value&gt;</code> in JetBrains Mono 700, bone on chip, 1-px deepslate stroke, 2-px radius, with a 6-px dot in the layer's colour. Values come only from the layer table.</p>
<p>{chips}</p>
<table><tr><th>Band</th><th>World Y</th></tr>
<tr><td class="nether">Nether (vanilla 0..127)</td><td class="mono">−400 to −273</td></tr>
<tr><td>Lower transition (Nether rock into deepslate)</td><td class="mono">−272 to −65</td></tr>
<tr><td class="ow">Overworld (vanilla)</td><td class="mono">−64 to 319</td></tr>
<tr><td>Upper transition (darkening sky, end-stone islets)</td><td class="mono">320 to 639</td></tr>
<tr><td class="end">End (vanilla 0..255)</td><td class="mono">640 to 895</td></tr>
<tr><td>End portal platform</td><td class="mono">689</td></tr></table>
<p class="muted">"32,768 blocks" is the Chunks3 engine's capacity. Use it only in technical copy, as "built on Chunks3, a cubic-chunks engine".</p>

<h2>Voice</h2>
<p>Plain, curious, a bit dry, like JR's casual dev commentary.</p>
<div class="grid g2">
<div class="do"><h3>Do</h3><ul><li>Lead with a player action: "Dig through deepslate into the real Nether."</li><li>Use real numbers from the layer table: "The End starts at Y 640."</li><li>Say what is full-size: "Every layer full-scale, nothing squeezed."</li></ul></div>
<div class="dont"><h3>Don't</h3><ul><li>Lore, "EPIC", clickbait slang.</li><li>Open with "worldgen overhaul".</li><li>Say "true height", or imply the Nether's 256-block build range.</li><li>Claim portal or dragon behaviour before it ships.</li></ul></div>
</div>
<p>Advancements: <b>Axis Mundi</b> (root), <b>Through the Floor</b>, <b>Above the Clouds</b>, <b>Dragon Overhead</b>.</p>

<h2>Do and don't: the marks</h2>
<div class="grid g2">
<div class="do"><h3>Do</h3><div class="ex">
<figure><div class="frame"><img class="px" src="{sym64}" width="64" height="64" alt=""></div>Integer scale, nearest-neighbour</figure>
<figure><div class="frame"><img class="px" src="{m("symbol-32.png")}" width="32" height="32" alt=""></div>Small sizes from the 16 map</figure>
</div></div>
<div class="dont"><h3>Don't</h3><div class="ex">
<figure><div class="frame"><img src="{sym64}" width="57" height="57" alt="" style="image-rendering:auto"></div>Non-integer or smoothed scaling</figure>
<figure><div class="frame"><img class="px" src="{sym64}" width="64" height="40" alt=""></div>Stretching</figure>
<figure><div class="frame"><img class="px" src="{sym64}" width="64" height="64" alt="" style="filter:drop-shadow(4px 4px 0 #000)"></div>Drop shadows</figure>
<figure><div class="frame"><img class="px" src="{sym64}" width="64" height="64" alt="" style="filter:hue-rotate(140deg)"></div>Recolouring the bands</figure>
</div></div>
</div>

<h2>Key art</h2>
<p>Flat pixel-vector cutaways of one world column, rendered from the layer table, so the Y-ticks sit at their true heights. The 16:9 hero is its own composition, not a crop.</p>
<div class="hero"><img src="{hero169}" alt="16:9 hero: wordmark and descriptor above a centred cutaway column"></div>
<p class="muted">Gallery screenshots (<code>shot-breach</code>, <code>shot-islets</code>, <code>shot-dragon-overhead</code>, <code>shot-shaft</code>, <code>shot-launch</code>) are real in-game captures, made later. The kit has none until they exist.</p>

<footer>
<p>Fonts: Jersey 15, Inter and JetBrains Mono, embedded here as WOFF2 subsets. Each is licensed under the SIL Open Font License 1.1, reproduced below.</p>
<pre>{H.escape((FONTS / "jersey15" / "OFL.txt").read_text())}</pre>
<pre>{H.escape((FONTS / "inter" / "OFL.txt").read_text())}</pre>
<pre>{H.escape((FONTS / "jetbrainsmono" / "OFL.txt").read_text())}</pre>
</footer>
</main></body></html>
"""
