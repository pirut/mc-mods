# Clamorworks screens: pixel layouts at GUI scale 1

**Brutalist and minimal. This replaces the earlier brass-and-enamel version of this file completely.**
The live version is in the mock page (`tools/mock/src/screens.js`); it draws every panel with the same calls as
`GuiGraphics.fill(x0, y0, x1, y1, argb)`, so numbers can be copied across. No texture files, no nine-slices, no bevels, no shadows,
no gradients, no rounded or cut corners. Only flat rectangles, item icons and the game font.

Everything fits the smallest Minecraft GUI (320 x 240). `leftPos = (width - W) / 2`, `topPos = (height - H) / 2`. Numbers are relative to
the panel. Rectangles are `(x, y, w, h)`. "Item at" is what you pass to `new Slot(..., x, y)`.

## 1. Rules

| name | hex | use |
| --- | --- | --- |
| PAPER | f2f1ed | every surface |
| INK | 111111 | type, 1 px rules, solid bars, finished things |
| MID | 5f5e5a | second text |
| GREY | c9c6bf | things that are not available, minor marks |
| PALE | dedbd4 | hover |
| SIGNAL | 2438e0 | **one thing per screen: what is happening right now** |

- SIGNAL is the progress bar on a machine, the card being researched on the loom, the player on the Din map, the fork on the HUD. Nothing else.
- All positions sit on the 18 px slot grid that starts at x = 7. Leave the empty space empty.
- Text: `drawString(..., false)`, no shadow. Sentence case. No label where the thing is plain: there is no "Inventory" label.

## 2. Parts

Every machine screen is made of these and nothing else.

**Panel, W x H.** `(0,0,W,H)` INK, `(1,1,W-2,H-2)` PAPER. Title at (8, 7) INK. Rule `(0,18,W,1)` INK.

**Cell, item at (x, y).** 1 px INK outline of `(x-1, y-1, 19, 19)`. Cells side by side share the line between them (pitch 18). Hover:
`(x, y, 17, 17)` PALE under the item. Count text right-aligned at x+17, top at y+9: drawn four times in PAPER, shifted 1 px left, right, up and down, then once in INK. No shadow.

**Result cell, item at (x, y).** 1 px INK outline of `(x-5, y-5, 27, 27)`.

**Line, from x0 to x1 at height y.** `(x0, y, x1-x0, 1)` INK, running from the last input cell to the result cell. Progress sits on it:
`(x0, y-5, round((x1-x0) * p), 5)` SIGNAL. It stops where it is when the machine waits.

**Block at (x, y), width w.** For power, fuel, fluids, stores. Name at (x, y) MID; value at (x, y+10) INK; rule `(x, y+27, w, 1)` INK;
bar on it `(x, y+22, round(w * fill), 5)` INK. Right-hand blocks start at x = 138 with w = 31.

**Button (x, y, w, 16).** `(x,y,w,16)` INK with PAPER text centred, top at y+4. Hover: text only changes to GREY. Off: 1 px GREY outline on PAPER, GREY text.

**Player inventory.** Cells at (8+18c, H-82+18r) and hotbar (8+18c, H-24). No label.

**Status text** at (8, sy): INK when something is wrong, MID when all is well. One short line.

## 3. Fabricator (bench, line, prime): 176 x 222

| part | place |
| --- | --- |
| panel, title, rule | as above |
| recipes | 9 x 3, items at (8+18c, 22+18r). **No grid lines.** Mouse wheel scrolls one row |
| chosen recipe | 1 px INK outline of its cell `(x-1,y-1,19,19)` |
| hovered recipe | `(x,y,17,17)` PALE. Tooltip: name, inputs, time |
| locked recipe | the item under `(x,y,16,16)` at b8f2f1ed. Tooltip adds "Needs Second Shift" |
| scroll mark | `(171, 22 + 54*first/rows, 2, 54*3/rows)` INK, only when there are more than 3 rows |
| rule | `(0, 78, 176, 1)` INK |
| inputs | `MachineSpec.inputs()` cells, 3 across: items at (8,86) (26,86) (44,86) (8,104) (26,104) (44,104). Draw only the cells the recipe uses; the rest stays empty paper |
| line | x0 = 62, x1 = 99, y = 103 (x0 = right edge of the used cells + 1, so it always touches them) |
| result | item at (104, 95), outline `(99,90,27,27)` |
| power | block at (138, 88), w 31: "Power", "94%" |
| status | (8, 127): "2 relay in 3.5 s" MID / "Needs coal" INK / "Result is full" INK / "Choose a recipe" INK |
| inventory | items (8,140), hotbar (8,198) |

Click chooses a recipe; clicking it again clears it.

## 4. Every other machine: 176 x 166

One row on one line: cells have items at y = 34, the line is at y = 42, blocks start at y = 28, result item at (104, 34). Status (8, 67). Inventory (8, 84), hotbar (8, 142).

| machine | row, left to right |
| --- | --- |
| burner_drill | cell (8,34) fuel; block (32, w 30) "Fuel"; line 68 to 99; result; block (138, w 31) "Ore", ore name as its value, fill = richness left |
| bore | block (8, w 46) "Ore"; line 60 to 99; result; block (138) "Power" |
| stone_kiln | cells (8,34) (26,34); cell (52,34) fuel with its own 3 px bar: rule `(51,57,19,1)`, bar `(51,54,19*f,3)`; line 70 to 99; result |
| arc_kiln | cells (8,34) (26,34); line 44 to 99; result; block (138) "Power" |
| mixer, 176 x 222 | recipes as the fabricator; cells (8,86) (26,86) (44,86); under them one short fluid row per fluid at y 108 and 118: name at (8,y) MID, rule `(38,y+7,24,1)`, bar `(38,y+3,24*f,4)` INK; line 62 to 99 at y 95; results, plain cells (104,86) (104,104), or for a fluid result a block (99, 88, w 30); block (138,88) "Power" |
| still, 176 x 200 | blocks (8, w 34) "Crude" and (48, w 34) "Steam"; line 86 to 99; result; second row: block (8, 62, w 34) "Power", block (99, 62, w 70) "Vapor"; status (8, 101), inventory (8,118), hotbar (8,176) |
| boiler | cell (8,34) fuel; blocks (32, w 30) "Fuel", (72, w 42) "Water", (124, w 45) "Steam" |
| steam_engine | blocks (8, w 48) "Steam", (66, w 48) "Load", (124, w 45) "Power" with "41 of 60" |
| intake_pump, tank | block (8, w 161): fluid name, "120 of 200" |
| seep_jack | block (8, w 118) "Crude"; block (138) "Power" |
| sunplate | block (8, w 161) "Power", "6 of 6" or "Night" |
| flywheel | block (8, w 161) "Stored", "1240 of 2000" |
| reckoner | six cells (8+18i, 34); block (138) "Power"; button `(7,62,109,16)` "Open the loom" in place of the status |
| great_bell | cell (8,34); block (32, w 82) "Castings", "12 of 60"; block (138) "Power"; button `(7,62,162,16)` "Ring", off until it can |
| bolt_turret | cells (8,34) (26,34); block (56, w 113) "Shots", "42" |
| lens_turret | block (8, w 161) "Power" |

## 5. Loom board (research): W x H grows with the window

`W = clamp(width - 16, 176, 400)`, `H = clamp(height - 16, 200, 260)`. The smallest window gives 304 x 224.

| part | place |
| --- | --- |
| title | (8, 7) "Loom"; right-aligned at W-8 the current tech, "Linked Up 42%" INK |
| field | `(1, 19, W-2, H-88)`, plain PAPER, clipped with `enableScissor`. Drag to move. A click on a card picks it and eases it to the middle (0.25 of the gap a tick) |
| rule | `(0, H-69, W, 1)` INK |
| name | (8, H-60) INK |
| blurb | (8, H-48) MID, wrapped to W-16, two lines, 10 px apart |
| cost | card items at (8+18i, H-24), then "x 40" at (12+18n, H-20) INK |
| button | `(W-75, H-24, 67, 16)`: "Start", or off: "Working", "Done", "Locked" |

**Tech card, 44 x 28**, at field (12 + 60*tech.x, 12 + 40*tech.y). A plain rectangle with a pattern of punched holes.
Icon at (5, 6) on a PAPER square `(4,5,18,18)`. Holes: 6 columns x 5 rows, 2 x 3 each, pitch 3 x 4, first at (25, 5).
Which holes a tech has: `((h >>> (col*5+row)) & 1) == 1` with `h = id.hashCode() * 0x9E3779B1`. Columns are punched left to right: column c once progress >= (c+1)/6.

| state | card | holes |
| --- | --- | --- |
| done | solid INK | all, PAPER |
| working | solid SIGNAL | by progress, PAPER |
| ready | PAPER, 1 px INK outline | none; marks 2 x 1 GREY in the middle of each place |
| locked | PAPER, 1 px GREY outline, icon under `(5,6,16,16)` at a6f2f1ed | none, no marks |
| picked (added) | 1 px INK outline of `(-3,-3,50,34)` | |

**Thread** from a needed card's right edge (x+44, y+14) across to `mx` = the later card's x - 4 - 3 * (tech.y mod 4) (each row has its own track, so threads to different cards never share a line), up or down, across to (x, y+14). 1 px; 2 px when both ends are done.
INK when the needed card is done, else GREY. Woven: draw all horizontal runs first, then clear 1 px of PAPER on both sides of each vertical and draw the vertical, so verticals pass over; then draw the last 2 px of the thread's own two horizontals again, so its corners stay closed. GREY first, INK last. Cards on top.

## 6. Din map: 176 x 200

| part | place |
| --- | --- |
| title | (8, 7) "Din", rule y 18 |
| map | 1 px INK outline of `(7,25,138,138)`; inside `(8,26,136,136)`: 17 x 17 chunks, 8 px each, player's chunk in the middle, north up |
| ground | water GREY, chunk that soaks sound (woods, snow, felt) PALE, else PAPER |
| loudness | one INK square centred in each cell: 1+ 2x2, 5+ 4x4, 15+ 6x6, 40+ the whole 8x8, so loud ground closes up into one black mass |
| nest | on the cell centre: 11x11 PAPER, 1 px INK outline 9x9, inside it 1, 2, 3 or 4 upright 1 px INK bars, 5 high, for the grade (Slate, Clay, Chalk, Obsidian) |
| player | 6x6 SIGNAL square with a 2x2 SIGNAL stub on the side they face, 1 px PAPER round both |
| key | five marks in 8x8 boxes at (149, 26+16i), numbers 0 / 1 / 5 / 15 / 40 at (160, 27+16i) MID |
| loudness here | the number at double size (`pose.scale(2)`), top left at (8, 172), INK |
| nearest nest | right-aligned at 169: (y 172) "Slate nest 7 NE" INK from `Din.nearestGeode`; (y 182) "wakes at 40" MID (`Waking.WAVE_MIN`) |

## 7. HUD strip (tuning fork): 82 x 15

Place: 4 px from the right and bottom edges. Shown while a tuning fork is in either hand, and for 10 seconds when a wave wakes.

| part | place |
| --- | --- |
| strip | `(0,3,82,9)` INK, `(1,4,80,7)` PAPER |
| wake part | `(61,4,1,7)` INK; `(62,4,19,7)` GREY |
| fork | `fx = 1 + 60 * min(1.3, din/40)`, rounded. Tines `(fx-2,0,1,12)` `(fx+2,0,1,12)`, yoke `(fx-2,12,5,1)`, stem `(fx,13,1,2)`, all SIGNAL, over the same shape grown by 1 px in PAPER |
| ring | the tines move 1 px apart and back every 2 ticks while din >= 15, every tick at 40+ |

The fork eases towards its value by 0.15 of the gap per tick.
