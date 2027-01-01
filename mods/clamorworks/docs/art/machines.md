# Base machines: what the code needs from the art

## Wanted by logistics (SPEC4, the Nether)

### Netherite belts: `netherite_belt`, `netherite_dive`, `netherite_divider`

The fourth tier, same shapes, names and blockstates as the other three: put `'netherite'` into `TIERS` in `belts.py` (the code makes its models, tiles and `netherite_surface` by the same names). 80 items a second: the
surface runs **8 pixels a tick**, half a tile.
- At that pace the far picture (`netherite_surface_anim`) must not look as if it stood still or flickered: no row of cleats with a period of 8, rather long streaks along the belt that are uneven over 16 pixels, and frames in between if the
  format allows it. Close by, the code draws the surface itself and moves it smoothly; there the normal cleats are right.
- Look: nearly black, warm grey iron with a thin edge of old gold on the rails; clearly not the stone belt from ten blocks away. Hood of the tunnel and corner stones of the divider to match.

### Echo Gate: `echo_gate` (model in `cw_models`, item model, blockstate by `facing`)

A stone and iron ring that people walk and ride through, on a low round platform with its battery in it. Takes 5 x 5 blocks and 6 high, the block itself in the middle at the bottom (model space: x and z from -32 to 48, y from 0 to 96, the middle at 8).
It stands across x; one goes through along z. `facing` is the side that is its front (north in the model).

- **Platform**: y 0 to 4, no higher, so that one just walks up. Round or with cut corners, inside 5 x 5.
- **Ring**: z 3 to 13. Outside x -32 to 48, up to y 84. **Free inside: x -22 to 38, y 4 to 72**, the corners of that may be rounded off by up to 10 pixels. The code's collision is exactly the two uprights and the beam outside of that.
- Made like something the works built around something found: blackstone and dark iron, held by clamps, with echo crystals set into it.
- Bones: `root` (baked: platform and ring). `crystal0` to `crystal7`: the crystals around the ring, each its own bone, glowing (`glow` 0 is off): the code lights them one after the other as the battery fills. `plate`: two small
  plates at the foot of the ring, front and back, near white, tinted with the gate's colour. `veil`: an empty bone with its pivot in the middle of the opening (8, 38, 8): there the code draws the shimmer.
- Anim `open` (length 1, once: clamps or an inner band lock into place when somebody steps up) and `work` (a loop, slow: an inner band turns a step at a time, or the crystals breathe).
- Texture `echo_veil` (16x16 tile, near white, see-through, repeats both ways): still ripples, like a pond seen from above, in hard pixels. The code tints it with the goal's colour, lets two layers of it drift, and draws it 60 x 68 pixels.

Owner of the code: machines. Look rules: SPEC.md section 1.

## Items (16x16, `tools/gen/items.py`)

| id | picture |
| --- | --- |
| `steel_blend` (Steel Blend) | a small heap of grey iron grit with black coal bits in it, in two tones, lying on nothing. Plainly a powder that still has to go into a furnace, and plainly not `steel_ingot`, gunpowder or `ember_grain` |

## Gone

`stone_kiln`: the vanilla furnace does it. Its model, blockstate and item model are deleted; don't generate them again.

## Bulk arm (done): `bulk_arm`

Same foot, arrow signs, bones and `swing` anim as the other arms (`root`, `turn`, `lower`, `upper`, `hand`, `finger0`, `finger1`, `hold`), blockstate by `facing`. Reach 1. In `swing` the two halves of the scoop
open underneath at the start and after 0.48. Highest point 2.5 blocks, farthest 1.6 from the middle: inside the box `ArmRenderer` gives now.

**Where the heap goes:** draw one and the same item at up to three bones, with `ItemDraw.held` as it is, no offsets of your own:

| bone | when | pixels from `hold`, seen along the arm |
| --- | --- | --- |
| `hold` | always | the middle, highest |
| `hold_2` | more than a third full | 2.2 left, 1.5 lower, 3 back, turned 30 degrees |
| `hold_3` | more than two thirds full | 2.2 right, 1.5 lower, 3 ahead, turned 30 degrees the other way |

## Power poles switched off: `line_post`, `pylon`

No second texture and no second model. Both have two new bones, and nothing changes as long as they are drawn as now:

- `glass`: the insulators. **Off: `options.boneTint.put("glass", 0x40464C)`.** They go from lit glass to dull slate.
- `lever`: a switch with a red grip on the right flank. Up is on. **Off: draw with the anim `"off"`, time 0** in place of `null`: it hangs out and down, which shows from far off. To let it swing, nothing else is needed than a `bone` rotation about z of 0..-125.
- Wires of a pole that is off: `WIRE` 0xFF2B2624 in place of 0xFF5A4238, and about 2.5 times the sag.

## Netherite belts and the Echo Gate: done by the art

- `netherite` is the fourth entry of `TIERS` in `belts.py`: all models, tiles and blockstates have the names of the other three.
- The cloth has **one glowing chevron to a block**, not one to half a block: at 8 px a tick a pattern that repeats every 8 px would stand still. `netherite_surface` therefore repeats every 16 px; draw it as the others.
  `netherite_surface_anim` runs at 4 px a tick, half the true pace, because 8 would leave two frames and no direction. Nobody sees it nearer than 48 blocks.
- `echo_gate` keeps your measures: free inside x -22..38, y 4..72, corners stepped by 10 px at the most; the gold bands stand in by a third of a pixel. Size field [5,6,5].
- A chunk model ends at -16..32, so `root` (baked) is only the middle of the platform. The rest of the platform and the whole ring are in the still bone **`frame`**, drawn by code like the moving ones. Nothing to do, but the gate needs a
  render box of its full size.
- More bones than asked: `jaw_0..3`. `open` closes them on the ring, `work` holds them closed and lets the crystals breathe in turn. With no anim they stand open.
- `plate` is two mats on the platform, before and behind the ring, to be tinted. `echo_veil` has its see-through in the pixels (four strengths), so it needs a translucent render type, not cutout.
