# Base machines: what the code needs from the art

Owner of the code: machines. Look rules: SPEC.md section 1.

## Items (16x16, `tools/gen/items.py`)

| id | picture |
| --- | --- |
| `steel_blend` (Steel Blend) | a small heap of grey iron grit with black coal bits in it, in two tones, lying on nothing. Plainly a powder that still has to go into a furnace, and plainly not `steel_ingot`, gunpowder or `ember_grain` |

## Gone

`stone_kiln`: the vanilla furnace does it. Its model, blockstate and item model are deleted; don't generate them again.
