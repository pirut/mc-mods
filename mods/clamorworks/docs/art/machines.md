# Base machines: what the code needs from the art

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
