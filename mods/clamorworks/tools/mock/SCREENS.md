# Clamorworks screens: pixel layouts at GUI scale 1

**Minecraft container screens in a stone tone.** Every position and size is the same as in the flat version of this file; only the drawing of
the parts changes, so in Java it is `Theme` and the bodies of the `Ui` methods (section 2 goes method by method), plus the few lines marked **changed**.
The live version is in the mock page (`tools/mock/src/screens.js`), drawn with the same calls as `GuiGraphics.fill`.
All shapes below are our own; do not blit vanilla container textures. The one exception is the button, which is the game's own widget.

Everything fits the smallest Minecraft GUI (320 x 240). `leftPos = (width - W) / 2`, `topPos = (height - H) / 2`. Numbers are relative to
the panel. Rectangles are `(x, y, w, h)`. "Item at" is what you pass to `new Slot(..., x, y)`.

## 1. Colours

| name | hex | use | was |
| --- | --- | --- | --- |
| PANEL | b8b7b2 | panel face | PAPER |
| LIGHT | e9e8e3 | lit top and left edges | |
| SHADE | 63625f | dark bottom and right edges of raised things | |
| EDGE | 1c1b1d | outer outline | |
| SLOT | 86857f | inside of slots and wells | |
| SLOT_DARK | 393836 | top and left edge of slots and wells | |
| TEXT | 404040 | all labels and values, no shadow | INK, MID |
| WARN | 7a2f1c | status text when something is wrong | INK in the status line |
| GLOW_LO / GLOW / GLOW_HI / GLOW_TOP | c8641e / f09a32 / ffd070 / fff2c0 | progress, power, fire, "working now" | SIGNAL |
| COPPER_LO / COPPER / COPPER_HI | 7a3b28 / c56f4e / e08f68 | finished things | INK on the loom |
| DEEP_LO / DEEP / DEEP_HI | 2b2b31 / 3a3a42 / 5e5f68 | loom field, locked cards, gauges | GREY |
| hover | 80ffffff | over the 16 x 16 inside of a slot, as vanilla does | PALE |
| VEIL / THIN_VEIL | b886857f / a63a3a42 | over an item that is only wanted or locked: in a slot / on a loom card | |

## 2. Parts

**`Ui.panel(w, h)`** raised panel, no rule under the title **(changed: drop the line at y 18)**
1. EDGE: `(2,0,w-4,h)` `(0,2,w,h-4)` `(1,1,w-2,h-2)` (so the corners step in by two).
2. LIGHT: `(2,1,w-4,2)` `(1,2,2,h-4)`.
3. SHADE: `(2,h-3,w-4,2)` `(w-3,2,2,h-4)`.
4. PANEL: `(3,3,w-6,h-6)`, and the two corner pixels where light meets shade: `(w-3,2,1,1)` `(2,h-3,1,1)`.

Title at (8, 7) TEXT.

**`Ui.cell(x, y)`** sunken slot, 18 x 18 at `(x-1, y-1)`: SLOT `(x-1,y-1,18,18)`; SLOT_DARK `(x-1,y-1,17,1)` `(x-1,y-1,1,17)`; LIGHT `(x,y+16,17,1)` `(x+16,y,1,17)`.
Hover `(x, y, 16, 16)`.

**Result slot, item at (x, y)**: the same sunken shape, 26 x 26 at `(x-5, y-5)`.

**Well (x, y, w, h)** (new helper, the same shape at any size): fill; SLOT_DARK `(x,y,w-1,1)` `(x,y,1,h-1)`; LIGHT `(x+1,y+h-1,w-1,1)` `(x+w-1,y+1,1,h-1)`.
Used for cells (fill SLOT), gauges and the loom field (fill DEEP_LO), the map.

**Arrow, from x0 to x1 at height y** (was the line; same x0, x1, y). Our own: a shaft of short belt bars and a stepped head. Let `h = x1 - 10`.
Bars: `(x, y-2, 4, 5)` for x = x0+3, x0+8, x0+13 ... while x+4 < h. Head: for i = 0..5 `(h+i, y-5+i, 1, 11-2*i)`, and the same one pixel to the left for i = 0.
Draw it all in SLOT with the top pixel row of each bar SLOT_DARK. Then clip to `x < x0 + (x1-x0)*p` and draw again in GLOW, top row of each bar GLOW_HI.

**`Ui.bar(x, y, w, h, fill, color)`** gauge: well `(x, y-1, w, h+2)` filled DEEP_LO, then inside `(x+1, y, round((w-2)*fill), h)` in the colour, its top row one step lighter.
Colours: power GLOW, stores GLOW, ore COPPER, fluids `Fluid.color()`.

**`Ui.block(x, y, w, ...)`**: name at (x, y), value at (x, y+10), both TEXT, then `bar(x, y+22, w, 5)`.

**Flame at (x, y), 13 x 12** (new). Rows as (x, w): 0 (6,1); 1 (5,2); 2 (5,3); 3 (4,4)(10,1); 4 (2,1)(4,5)(10,1); 5 (2,2)(5,6); 6 (2,9); 7, 8, 9 (1,11); 10 (2,9); 11 (3,7).
All of it in SLOT first. The burning part is the lowest `ceil(12 * left)` rows: GLOW_LO in rows 0-5, GLOW below, with a core in GLOW_HI: 6 (6,2); 7 (5,3); 8, 9, 10 (4,5); 11 (5,3).

**`Ui.button`**: the game's own button sprite (`widget/button`, `_highlighted`, `_disabled`, nine-sliced) at the same rectangle, text white with shadow (a0a0a0 when off), top at y+4.

**`Ui.count`**: as vanilla, white with shadow, right-aligned at x+17, top at y+9. A wanted amount (ghost) is ffd070.

**`Ui.note`**: use the game's own tooltip.

## 3. Fabricator (bench, line, prime): 176 x 222

| part | place |
| --- | --- |
| panel, title | as above |
| recipes | 9 x 3 cells, items at (8+18c, 22+18r), **changed: draw a cell for every place**, empty ones too. Mouse wheel scrolls one row |
| chosen recipe | 1 px GLOW_HI outline of `(x-1,y-1,18,18)`, slot fill DEEP |
| locked recipe | VEIL over the item. Tooltip adds "Needs Second Shift" |
| scroll mark | `(171, 21, 2, 54)` SHADE; thumb `(171, 21 + 54*first/rows, 2, 54*3/rows)` LIGHT |
| rule at y 78 | **changed: gone** |
| inputs | `MachineSpec.inputs()` cells, 3 across: items at (8,86) (26,86) (44,86) (8,104) (26,104) (44,104). Only the cells the recipe uses |
| arrow | x0 = 62, x1 = 99, y = 103 (x0 = right edge of the used cells; y = 95 when only the top row is used) |
| result | item at (104, 95), or (104, 87) when y = 95 |
| power | block at (138, 88), w 31: "Power", "94%" |
| status | (8, 127): "2 relay in 3.5 s" TEXT; "Needs coal", "Result is full", "Choose a recipe" WARN |
| inventory | items (8,140), hotbar (8,198) |

Click chooses a recipe; clicking it again clears it.

## 4. Every other machine: 176 x 166

One row: cells have items at y = 34, the arrow is at y = 42, blocks start at y = 28, result item at (104, 34). Status (8, 67). Inventory (8, 84), hotbar (8, 142).

| machine | row, left to right |
| --- | --- |
| burner_drill | cell (8,34) fuel; **changed: flame (34, 36)** in place of the "Fuel" block; arrow 68 to 99; result; block (138, w 31) "Ore", ore name as its value, fill = richness left |
| bore | block (8, w 46) "Ore"; arrow 60 to 99; result; block (138) "Power" |
| stone_kiln | cells (8,34) (26,34); cell (52,34) fuel; **changed: flame (54, 19)** above it in place of the small bar; arrow 70 to 99; result |
| arc_kiln | cells (8,34) (26,34); arrow 44 to 99; result; block (138) "Power" |
| mixer, 176 x 222 | recipes as the fabricator; cells (8,86) (26,86) (44,86); under them one row per fluid at y 108 and 118: name at (8,y), `bar(38, y+1, 24, 5)`; arrow 62 to 99 at y 95; results, cells (104,86) (104,104), or for a fluid result a block (99, 88, w 30); block (138,88) "Power" |
| still, 176 x 200 | blocks (8, w 34) "Crude" and (48, w 34) "Steam"; arrow 86 to 99; result; second row: block (8, 62, w 34) "Power", block (99, 62, w 70) "Vapor"; status (8, 101), inventory (8,118), hotbar (8,176) |
| boiler | cell (8,34) fuel; **changed: flame (34, 36)**; blocks (72, w 42) "Water", (124, w 45) "Steam" |
| steam_engine | blocks (8, w 48) "Steam", (66, w 48) "Load", (124, w 45) "Power" with "41 of 60" |
| intake_pump, tank | block (8, w 161): fluid name, "120 of 200" |
| seep_jack | block (8, w 118) "Crude"; block (138) "Power" |
| sunplate | block (8, w 161) "Power", "6 of 6" or "Night" |
| flywheel | block (8, w 161) "Stored", "1240 of 2000" |
| reckoner | six cells (8+18i, 34); block (138) "Power"; button `(7,62,109,16)` "Open the loom" in place of the status |
| great_bell | cell (8,34); block (32, w 82) "Castings", "12 of 60"; block (138) "Power"; button `(7,62,162,16)` "Ring", off until it can |
| bolt_turret | cells (8,34) (26,34); block (56, w 113) "Shots", "42" |
| lens_turret | block (8, w 161) "Power" |

An arrow shorter than 16 px (still) has no bars, only its head.

## 5. Loom board (research): W x H grows with the window

`W = clamp(width - 16, 176, 400)`, `H = clamp(height - 16, 200, 260)`. The smallest window gives 304 x 224.

| part | place |
| --- | --- |
| title | (8, 7) "Loom"; right-aligned at W-8 the current tech, "Linked Up 42%" |
| field | **changed:** well `(7, 18, W-14, H-88)` filled DEEP_LO, with 1 px lines DEEP `(x, .., 1, ..)` every 8 px that move with the drag (the warp). Cards and threads are clipped 1 px inside it. Drag to move; a click on a card picks it and eases it to the middle (0.25 of the gap a tick) |
| rule | **changed: gone** |
| name, blurb | (8, H-60) and (8, H-48), the blurb wrapped to W-16, two lines, 10 px apart, TEXT |
| cost | cells, items at (8+18i, H-24), then "x 40" at (12+18n, H-20) |
| button | `(W-75, H-24, 67, 16)`: "Start", or off: "Working", "Done", "Locked" |

**Tech card, 44 x 28**, at field (12 + 60*tech.x, 12 + 40*tech.y). A raised tile with a pattern of punched holes.
Draw: EDGE `(x,y,44,28)`; body `(x+1,y+1,42,26)`; lit edge `(x+1,y+1,41,1)` `(x+1,y+1,1,25)`; dark edge `(x+2,y+26,41,1)` `(x+42,y+2,1,25)`. Then a cell for the icon with the item at (5, 6), then the holes.
Holes: 6 columns x 5 rows, 2 x 3 each, pitch 3 x 4, first at (24, 5). Which holes a tech has: `((h >>> (col*5+row)) & 1) == 1` with `h = id.hashCode() * 0x9E3779B1`.
Column c is punched once progress >= (c+1)/6. A place that is not punched yet shows a 2 x 1 mark in the dark-edge colour in its middle row.

| state | body / lit / dark | holes |
| --- | --- | --- |
| done | COPPER / COPPER_HI / COPPER_LO | all, EDGE |
| working | PANEL / LIGHT / SHADE, and the 1 px outline is GLOW, blinking to GLOW_HI 10 ticks on, 10 off | by progress, EDGE |
| ready | PANEL / LIGHT / SHADE | none, marks |
| locked | DEEP / DEEP_HI / DEEP_LO, THIN_VEIL over the icon, its cell fill DEEP_LO | none, no marks |
| picked (added) | 1 px GLOW_TOP outline of `(-2,-2,48,32)` | |

**Thread** from a needed card's right edge (x+44, y+14) across to `mx` = the later card's x - 4 - 3 * (tech.y mod 4) (each row has its own track), up or down, across to (x, y+14). **Changed: always 2 px thick.**
Both done: COPPER_HI. Needed card done: PANEL. Else DEEP_HI. Woven: draw all horizontal runs first, then clear 1 px of DEEP_LO on both sides of each vertical and draw the vertical, so verticals pass over;
then draw the last 2 px of the thread's own two horizontals again, so its corners stay closed. Dull threads first, copper last. Cards on top.

## 6. Din map: 176 x 200

| part | place |
| --- | --- |
| title | (8, 7) "Din" |
| map | well `(7,25,138,138)`; inside `(8,26,136,136)`: 17 x 17 chunks, 8 px each, player's chunk in the middle, north up |
| ground | grass 7d9a58, water 4a76a8, chunk that soaks sound (woods, snow, felt) 4f7444; each chunk has a 1 px darker right and bottom edge (x 0.92) |
| loudness | a square centred in each cell: 1+ 2x2, 5+ 4x4, 15+ 6x6 in EDGE; 40+ the whole 8x8 in GLOW_LO with a 4x4 GLOW_HI middle |
| nest | on the cell centre: 11x11 EDGE, 9x9 in the grade's stone, inside it 1, 2, 3 or 4 upright bars 1 x 5 in the seam colour. Slate 66748a/ffb347, Clay 8a5040/fff4e2, Chalk d9d4c6/d0203a, Obsidian 26232c/4dff9a |
| player | 6x6 white square with a 2x2 white stub on the side they face, 1 px EDGE round both |
| key | wells 10 x 10 at (148, 25+16i) filled 7d9a58 with the five marks inside, numbers 0 / 1 / 5 / 15 / 40 at (160, 27+16i) |
| loudness here | the number at double size (`pose.scale(2)`), top left at (8, 172) |
| nearest nest | right-aligned at 169: (y 172) "Slate nest 7 NE" from `Din.nearestGeode`; (y 182) "wakes at 40" (`Waking.WAVE_MIN`) |

## 7. HUD strip (tuning fork): 82 x 15

Place: 4 px from the right and bottom edges. Shown while a tuning fork is in either hand, and for 10 seconds when a wave wakes.

| part | place |
| --- | --- |
| strip | `(0,3,82,9)` EDGE, `(1,4,80,7)` DEEP, `(1,4,80,1)` DEEP_HI |
| wake part | `(61,4,20,7)` GLOW_LO, `(61,4,20,1)` GLOW |
| fork | `fx = 1 + 60 * min(1.3, din/40)`, rounded. Tines `(fx-2,0,1,12)` `(fx+2,0,1,12)`, yoke `(fx-2,12,5,1)`, stem `(fx,13,1,2)`, all LIGHT, over the same shape grown by 1 px in EDGE |
| ring | the tines move 1 px apart and back every 2 ticks while din >= 15, every tick at 40+ |

The fork eases towards its value by 0.15 of the gap per tick.
