# Axis Mundi: copy

The portal, dragon and advancement lines below are checked by the client play-test (`axismundi-client-playtest.yml`) and the NeoForge integration tests. If that behaviour changes, update the lines here too.

## Name

- **Name / store title field:** `Axis Mundi` (exactly this; Modrinth §5.2 wants the name only)
- **Mod id:** `axismundi`
- **Descriptor (summary):** The Nether below. The End above. One world.
- **Tagline:** Dig to the Nether. Climb to the End.

## Store blurbs

**Short** (summary fields, about 120 characters):

> The Nether below. The End above. One world. The real vanilla Nether, Overworld and End, stacked at full scale.

**Long** (README body, CurseForge description):

> Axis Mundi stacks the real Nether, Overworld and End into one world. Dig down through the deepslate and you reach the Nether. Climb high enough and the sky darkens into the End.
>
> - **Every layer full-scale, nothing squeezed.** The Nether, the Overworld and the End are the real vanilla generators at full vanilla scale, stacked on cubic chunks.
> - **Full-scale vanilla terrain and structures for your seed, with reworked seams.** The Nether's roof and the Overworld's floor are replaced by transition bands.
> - **Blended seams you can dig or fly through.** Between Y −272 and −65, deepslate gives way to blackstone. Between Y 320 and 639, the sky darkens into end-stone islets.
> - **Portals become shafts.** A Nether portal lit in the Overworld takes you straight down to the same X and Z in the Nether, and back.
> - **The End portal launches you up** to the End, which starts at Y 640.
> - **The dragon fight happens in the End layer of the same world.**
>
> Built on Chunks3, a cubic-chunks engine. NeoForge and Fabric, Minecraft 1.21.1.

**Layer table** (for docs and the wiki; the only Y numbers copy may use):

| Band | World Y |
|---|---|
| Nether (vanilla 0..127) | −400 to −273 |
| Lower transition (Nether rock into deepslate) | −272 to −65 |
| Overworld (vanilla) | −64 to 319 |
| Upper transition (darkening sky, end-stone islets) | 320 to 639 |
| End (vanilla 0..255) | 640 to 895 |
| End portal platform | 689 |

## Video

- **Title pattern:** I Put All 3 Minecraft Dimensions in One World | Axis Mundi
- **Thumbnail hooks (3 words):** THROUGH THE FLOOR (Nether breach, chip `Y −180`), REACH THE END (End ascent, chip `Y 700`)
- **Trailer title card:** AXIS MUNDI / The Nether below. The End above. One world.
- **Layer cards:** NETHER `Y −400 to −273`, OVERWORLD `Y −64 to 319`, END `Y 640 to 895`

## In game

- **World preset name:** Axis Mundi
- **World preset description:** The Nether below, the End above, one world. Every layer full-scale.
- **Splash lines:**
  - Dig to the Nether!
  - The End is up!
  - Y 640 and climbing!
- **Advancements:**
  - **Axis Mundi** (root): One world, three layers.
  - **Through the Floor:** Dig down into the Nether. (Trigger: reaching Y −273 or below, the Nether layer.)
  - **Above the Clouds:** Climb into the upper transition. (Trigger: reaching Y 320 or above.)
  - **Dragon Overhead:** Fight the dragon in the End layer of the same world. (Trigger: killing the dragon there.)

## README section dividers

The dividers are decorative. Put the heading in plain Markdown text above each one, and use this alt text.

| File | Heading | Alt text |
|---|---|---|
| `divider-nether.png` | The Nether | Pixel strip of Nether rock over a lava sea. |
| `divider-overworld.png` | The Overworld | Pixel strip of grass hills over stone. |
| `divider-end.png` | The End | Pixel strip of end-stone islands in a dark sky. |
| `divider-features.png` | Features | The world column on its side: End, sky, Overworld, deepslate, Nether. |
| `divider-compatibility.png` | Compatibility | Pixel strip of mottled deepslate and blackstone. |

## Credits

- Axis Mundi by JR Bussard.
- Built on Chunks3, a cubic-chunks engine (mc-mods).
- Fonts: Jersey 15 (Sarah Cadigan-Fried), Inter (Rasmus Andersson), JetBrains Mono (JetBrains). All SIL Open Font License 1.1.
- Brand kit: hand-written SVG, pixel maps and scripted renders (`branding/build.py`). The code, the kit scripts and this copy were written with AI coding agents.

## CurseForge AI-content policy (checked 2026-11-28)

CurseForge's [Moderation Policies](https://support.curseforge.com/support/solutions/articles/9000197279-moderation-policies) (page "Modified on: Thu, 22 Oct, 2026") do **not** ban AI-made images. Their one AI rule, "AI Misleading Content Disclosure", says an AI-modified (generated, edited or enhanced) showcase image that may misrepresent the mod's actual content must carry a clear and visible disclaimer, on the image or in the description. The same page requires avatars to be 400×400 px, not a solid colour, and not WebP.

So, per spec §1, CurseForge is not treated like Modrinth:

- The kit's art may be used on CurseForge, including `export/repo/curseforge-avatar-400.png` and the README header in the description.
- The hero and layer art are illustrations, not screenshots. When any of it goes in the gallery, add this under it: *"Illustration made with scripted vector art, not an in-game screenshot."*
- Re-check the page before each new CurseForge upload; it changes.

## Modrinth §6.1 disclosure

Modrinth's Content Rules §6.1 require the "Contains AI-generated content" disclosure when a substantial portion of the code, any asset, or the page copy is AI output. That applies here: the code and this copy are AI-written. Tick the disclosure on the Modrinth project.

Per §6.2, no image from this kit goes on the Modrinth page. Use raw, unedited in-game screenshots or art JR draws himself, drawn independently of this kit (not a trace, recolour or copy of anything in it), and keep the description text-only otherwise. Do not mirror this README into Modrinth.
