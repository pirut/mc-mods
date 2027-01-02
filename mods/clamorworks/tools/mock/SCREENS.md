# Clamorworks screens: pixel layouts at GUI scale 1

Minecraft container screens in a stone tone, with copper as the one accent. The drawing lives in `client/screen/`: **`Theme.java` has the colours,
`Ui.java` the parts**, and they are the reference. The mock page (`tools/mock/src/screens.js`) draws the same parts with the same calls, so the page shows
what the game shows; change both together. Two things on the page are stand-ins: the pixel font and the button (the game uses its own font and button widget).

Everything fits the smallest Minecraft GUI (320 x 240). `leftPos = (width - W) / 2`, `topPos = (height - H) / 2`. Numbers are relative to
the panel. Rectangles are `(x, y, w, h)`. "Item at" is what you pass to `new Slot(..., x, y)`.

## 1. Colours (`Theme`)

| group | face / light / dark | use |
| --- | --- | --- |
| STONE | c3c2bd / f7f6f1 / 5b5a57, edge 000000 | the raised panel |
| SLOT | 8b8a87 / faf9f5 / 38373a | slots, the recipe tray; WELL 2b2b31 is the inside of gauges |
| PLATE | a9a8a4 / d9d8d3 / 6b6a68 | recipes and techs that can be had |
| DIM | 5e5f68 / 73747d / 3a3a42 | the ones that can't yet |
| COPPER | c56f4e / e9a17c / 7a3b28 | progress, power, what is done or chosen |
| FIRE | c8641e / f09a32 / ffd070 / fff2c0 | the flame, loud ground |
| text | LABEL 404040, SOFT 5a5955 (names beside a value, blurbs), ALERT 7a3b28 (something is missing) | no shadow |
| veils | SLOT_VEIL b08b8a87, DIM_VEIL 985e5f68 (argb) | over an item that is wanted, or locked |

State always shows by shape or fill as well as colour.

## 2. Parts (`Ui`)

| part | size |
| --- | --- |
| `panel(w, h)` | black edge with the corners knocked off, 2 px light and dark rims. Title at (8, 7). No rule under it |
| `sunken(x, y, w, h)` / `raised(...)` | 1 px frame inside the rectangle |
| `slot(x, y)` / `bigSlot(x, y)` | 18 x 18 at (x-1, y-1) / 26 x 26 at (x-5, y-5) |
| `arrow(x, y, w, done)` | shaft 6 high, head 8 wide in four 2 px steps (14, 10, 6, 2 high), middle at y; the done part is copper |
| `gauge(x, y, w, h, fill)` | sunken, a dark score every 6 px |
| `block(x, y, w, ...)` | name at y, value at y+10, `gauge(x, y+20, w, 8)` |
| `flame(x, y, left)` | 14 x 14, burns down from the top |
| `drop(x, y, color)` | 16 x 16, for a result that is a fluid |

Player inventory: slots at (8+18c, H-82+18r) and hotbar (8+18c, H-24). No label.

## 3. Fabricator (stone, iron, diamond): 176 x 222

| part | place |
| --- | --- |
| panel, title | as above |
| recipes | tray `sunken(6, 20, 164, 56)`, in it 9 x 3 raised 18 x 18 plates, items at (8+18c, 22+18r). Mouse wheel scrolls one row |
| chosen recipe | copper plate with a PLATE inset `(x+1, y+1, 14, 14)` |
| locked recipe | DIM plate, DIM_VEIL over the item. Tooltip adds "Needs Second Shift" |
| scroll mark | `(171, 21, 2, 54)`, thumb `(171, 21 + 54*first/rows, 2, 54*3/rows)`, only with more than 3 rows |
| inputs | `MachineSpec.inputs()` cells, 3 across: items at (8,86) (26,86) (44,86) (8,104) (26,104) (44,104). Only the cells the recipe uses |
| arrow | from the last ingredient to the result: `arrow(x0+1, 103, 99-x0-3, done)` with x0 = 8 + 18 * min(3, ingredients) |
| result | item at (104, 95) |
| power | block at (138, 88), w 31: "Power", "94%" |
| status | (8, 127): "2 Relay in 3.5 s" LABEL; "Needs coal", "Result is full", "Choose a recipe" ALERT |
| inventory | items (8,140), hotbar (8,198) |

Click chooses a recipe; clicking it again clears it.

## 4. Every other machine: 176 x 166

One row: cells have items at y = 34, the arrow is at y = 42, blocks start at y = 28, result item at (104, 34). Status (8, 67). Inventory (8, 84), hotbar (8, 142).

| machine | row, left to right |
| --- | --- |
| burner_drill | cell (8,34) fuel; "Fuel" (32, 28) with the flame (35, 39) under it; arrow 68 to 99; result; block (132, w 37) "Ore", ore name as its value, fill = richness left |
| bore | block (8, w 46) "Ore"; arrow 60 to 99; result; block (138) "Power" |
| arc_kiln | cell (8,34); arrow 30 to 99; result; block (138) "Power" |
| mixer, 176 x 222 | recipes as the fabricator; cells (8,86) (26,86) (44,86); under them one row per fluid at y 108 and 118: name at (8,y), `gauge(40, y, 40, 8)`; arrow 62 to 99 at y 95; results, cells (104,86) (104,104), or for a fluid result a block (99, 88, w 30); block (138,88) "Power" |
| still, 176 x 200 | blocks (8, w 34) "Crude" and (48, w 34) "Steam"; arrow 86 to 99; result; second row: block (8, 62, w 34) "Power", block (99, 62, w 70) "Vapor"; status (8, 101), inventory (8,118), hotbar (8,176) |
| boiler | cell (8,34) fuel; "Fuel" (32, 28) with the flame (35, 39) under it; blocks (72, w 42) "Water", (124, w 45) "Steam" |
| steam_engine | blocks (8, w 48) "Steam", (66, w 48) "Load", (124, w 45) "Power" with "41 of 60" |
| intake_pump, tank | block (8, w 161): fluid name, "120 of 200" |
| seep_jack | block (8, w 118) "Crude"; block (138) "Power" |
| sunplate | block (8, w 161) "Power", "6 of 6" or "Night" |
| flywheel | block (8, w 161) "Stored", "1240 of 2000" |
| reckoner | six cells (8+18i, 34); block (138) "Power"; button `(7,62,109,16)` "Open research" in place of the status |
| great_bell | cell (8,34); block (32, w 82) "Castings", "12 of 60"; block (138) "Power"; button `(7,62,162,16)` "Ring", off until it can |
| bolt_turret | cells (8,34) (26,34); block (56, w 113) "Shots", "42" |
| lens_turret | block (8, w 161) "Power" |
| turbine | blocks (8, w 52) "Dry steam", (66, w 50) "Hot water", (124, w 45) "Power" |

**What plates come to**, at a machine's side: under the plates the bar for the next thing for nothing (only if something is given for nothing), then a line each, 9 px apart, for Speed, Power or Fuel, Noise and Extra,
as far as they aren't 100%: name in SOFT at x 183, number right-aligned at 240, green 2f6b4a when better than without plates, ALERT when worse. The condition follows below. Pointed at, it also says what each thing made costs.

**Heavy industry** has its insides in `client/heat/` (`HeatPanel` and one class a machine); panel, title, slots, power and the side panel are the machine screen's. In tune = GREEN 6fb093, alarm = RED c23a2c.

| machine | place |
| --- | --- |
| ember_reactor, 176 x 200 | heat: standing glass `sunken(8, 20, 14, 76)`, 0 to 1150 degrees from the bottom up, filled in FIRE, GREEN in the band, RED from 900. Band 560 to 760 tinted 2f5446 inside and bracketed in GREEN at x 23; red line at 900. Degrees at (28, height of the fill, at most y 76). Alarm: a red frame round the glass, blinking, and a bell under the degrees. Cracked: a black crack down the glass, and a blinking copper frame round the frame's slot |
| | cells (74,28); `arrow(94, 36, 24, burnt)`; ash, big, (127,28); frame (152,28). Blocks (74, 54, w 44) "In tune" "84%", (125, 54, w 44) "Makes" "656" |
| | drive, y 84, 14 high: "Drive" right-aligned at 71; button "-" (74, w 16); five raised plates 11 wide at 92+12i with their number, COPPER up to the drive (4 and 5, at which it can crack, in RED), DIM while redstone holds it or it is cracked; button "+" (153, w 16). A click on a plate sets that drive. Status (8, 101) |
| tuning_mast, 176 x 166 | "Gives 40% of" (8,20); plates (8,34) (26,34) (44,34), in the panel and not at its side; "within 6 blocks" (8,54); map `sunken(88, 17, 47, 47)`: 15 x 15 blocks, 3 px each, north up, the mast in the middle, machines that take plates as raised footprints, COPPER while it runs, else DIM; block (138) "Power" |
| pump, 176 x 166 | button (126, 4, 43, 14) "On" / "Off", dead while redstone holds it; block (8, w 44) the side of the world it takes from, "64%"; "480/s" centred over `arrow(56, 46, 28)` with drops running along it, a gate across it when shut; block (88, w 44) the side it pushes to; block (138) "Power" |
| heat_exchanger, 176 x 166 | rows "Water" (8,28) and "Hot water" (8,42) with `gauge(60, y, 32, 8)`; standing glass `sunken(99, 20, 12, 42)`, 0 to 900 degrees, marks at 260 and 700; block (118, w 51) "Dry steam" |
| echo_chamber, 176 x 238 | like the mixer, and a line more at y 130: "Noise 320" at x 8, gauge (74, 130, 62, 8) in turquoise 8ff0df, a quarter of it for each doubling of the pace, "2.1x" right-aligned at 168. No echo: "No echo" in the alert colour. Status at y 143 |
| din_dynamo, 176 x 166 | block "Noise here" (8, 28, 104) filled by what it is worth; block Power (124, 28, 45) |
| hush_post, 176 x 166 | crystal slot (8, 34), under it a gauge (7, 54, 18, 5) of what is left of the one at work; block "Swallows" (32, 28, 96); block Power |
| deep_drill, 176 x 222 | the mixer's tray; no slots on the left, the arrow starts there; grease at y 108 as a mixer's fluid; result (104, 86) |
| lava_engine, 176 x 166 | like the steam engine |

## 5. Research (`LoomScreen`): W x H grows with the window

`W = clamp(width - 16, 176, 520)`, `H = clamp(height - 16, 200, 340)`. The smallest window gives 304 x 224.

| part | place |
| --- | --- |
| title | (8, 7) "Research" (`screen.loom`) |
| systems | raised plates 17 x 15 at (62+18i, 3), COPPER for the one that is on, its icon at three quarters size at (+2.5, +1.5), its name as a tooltip: Everything (book), Factory (cog, rows 0-7), Trains (rail, 8-9), Drones (feather, 10-12), Logic (comparator, 13-14), Gear and defence (crossbow, 15-18), Heavy industry (blast furnace, 19+). A system shows its own techs and the ones they need; rows without any take no room |
| search | text box (W-94, 3, 86, 14), hint "Search". Looks in names and in what a tech unlocks. What it didn't find gets a veil b0202024; nothing found turns the words ff6060. Enter goes to the next one found |
| field | `sunken(7, 18, W-14, H-88)`; inside it, clipped 1 px in, deepslate tiles darkened by 78000000, moving with the drag. Mouse wheel zooms: 0.25, 0.35, 0.5, 0.7, 1; below 0.45 a card only shows its icon, 26 px wide. A click on a card picks it and eases it to the middle (0.25 of the gap a tick) |
| name, percent | (8, H-60); right-aligned at W-8 in ALERT how far the current tech is, with its name when another one is picked |
| blurb | (8, H-48), wrapped to W-16, two lines, 10 px apart, SOFT |
| cost | items at (8+18i, H-24), then "x 40" at (12+18n, H-20) |
| button | `(W-75, H-25, 67, 18)`: "Start", or off: "Working", "Done", "Locked" |

On the page a phone held upright is narrower than any game window. There the systems get a line of their own under the title, the field starts at y 41, and search and zoom also
have controls under the picture.

**Tech card, 44 x 28**, at field (12 + 60*tech.x, 12 + 40*row). A raised plate with a dark 1 px outline round it: icon slot `sunken(4, 5, 18, 18)`, item at (5, 6), then the punched holes.
Holes: 6 columns x 5 rows, 2 x 3 each, pitch 3 x 4, first at (25, 5). Which holes a tech has: `((h >>> (col*5+row)) & 1) == 1` with `h = id.hashCode() * 0x9E3779B1`.
Column c is punched (WELL) once progress >= (c+1)/6; until then a 2 x 1 mark in PLATE_DARK.

| state | plate |
| --- | --- |
| done | COPPER |
| working | PLATE, with COPPER creeping over it from the left up to `44 * progress` and a glowing 1 px front |
| ready | PLATE |
| locked | DIM, DIM_VEIL over the icon, no marks |
| picked (added) | the outline is white and 2 px thick |

**Thread** from a needed card's right edge (x+44, y+13) across to `mid` = the later card's x - 5 - 3 * (tech.y mod 4) (each row has its own track), up or down, across to (x, y+13). 2 px thick with a 1 px dark edge.
COPPER when both are done, PLATE_LIGHT when only the needed one is, else DIM_LIGHT. Level runs first, uprights over them, cards on top.

## 6. Din map: 176 x 200

| part | place |
| --- | --- |
| title | (8, 7) "Noise" (`screen.din`) |
| map | `sunken(7, 25, 138, 138)`; inside `(8,26,136,136)`: 17 x 17 chunks, 8 px each, player's chunk in the middle, north up |
| ground | grass 7f9650, water 4b6ca8, chunk that soaks sound (woods, snow, wool) 55753d, each with three 2 px speckles in a lighter and a darker tone |
| loudness | a raised copper block centred in each cell: 1+ 2x2, 5+ 4x4, 15+ 6x6; 40+ the whole 8x8 in FIRE |
| nest | 11x11 black, 9x9 raised stone in the grade's colour, two 2x2 eyes. Slate 5f6b7a/ffb347, Clay 8e4f3c/ffffff, Chalk d8d3c2/c4283c, Obsidian 232128/7dffa8 |
| player | 6x6 white with a 2x2 stub on the side they face, 1 px black round both |
| key | `sunken(148, 25+16i, 10, 10)` with the five marks, numbers 0 / 1 / 5 / 15 / 40 at (160, 27+16i) |
| loudness here | the number at double size, top left at (8, 172); ALERT at or over the wake level |
| nearest nest | right-aligned at 168: (y 172) "Slate nest 7 NE"; (y 182) "wakes at 40" SOFT (`Waking.WAVE_MIN`) |

## 7. HUD strip (tuning fork): 82 x 15

Place: 4 px from the right and bottom edges. Shown while a tuning fork is in either hand, and for 10 seconds when a wave wakes.

| part | place |
| --- | --- |
| strip | `(0,3,82,9)` black, `(1,4,80,7)` WELL, its hot end `(62,4,19,7)` 5a2a1c behind a FIRE_CORE line at x 61; filled from the left up to the fork in COPPER, FIRE at 40+ |
| fork | `fx = 1 + 60 * min(1.3, din/40)`, rounded. Tines `(fx-2,0,1,12)` `(fx+2,0,1,12)`, yoke `(fx-2,12,5,1)`, stem `(fx,13,1,2)`, all e6e6e6, over the same shape grown by 1 px in black |
| ring | the tines move 1 px apart and back every 2 ticks while din >= 15, every tick at 40+ |

The fork eases towards its value by 0.15 of the gap per tick.

## 8. Train route (`TrainScreen`): 248 x 234

| part | place |
| --- | --- |
| name | text box (8, 5, 150, 14) |
| go | button (178, 4, 62, 16): "Go" / "Stop" |
| stops | five rows, y = 24 + 20r, 18 high; an empty one is `sunken(8, y, 233, 18, PLATE)`. Mouse wheel scrolls |
| in a row | buttons: number, ">" for the stop it is going to (8, w 16); station (26, w 82); when it leaves (110, w 58) "until full", "until empty", "for", "until quiet", "on signal"; "-" (170, w 11); the number in `sunken(181, y, 27, 18, PLATE)`: "20s", "<60s" for the longest it waits, "-" for no end; "+" (208, w 11); "^" (220, w 10) moves it up; "x" (231, w 10) |
| station list | hangs under its button: (26, y+18), 112 wide, lines 12 high, at most 8, COPPER under the pointer |
| add | button (8, 124, 84, 16) "Add a stop" |
| status | (96, 128), cut off at 146 wide: "On the way to Works", ALERT when something is wrong |
| fuel | "Fuel" (182, 150), flame (222, 147), three slots (182+18i, 162) |
| load | SOFT at x 182: "Cars: 3" (y 184), "Cargo: 61%", "Tanks: 40%", 11 px apart |
| inventory | items (8, 151), hotbar (8, 209) |

## 9. How it's made (`HandbookScreen`): W x H grows with the window

`W = clamp(width - 16, 176, 380)`, `H = clamp(height - 16, 200, 320)`. What is on a page comes from `core/Ways`; the mock reads the same through `DumpCore.java`.

| part | place |
| --- | --- |
| top left | three plates 17 x 15 at (8+18i, 3): arrow back, the list (book, COPPER while it shows), research board |
| title, search | (66, 7); text box (W-94, 3, 86, 14) |
| page | from y 21 to H-8, W-22 wide, clipped; a bar 4 wide at W-11 when it is longer |
| head | `sunken(8, y, 36, 36)` with the item at twice its size, name at (50, y+2), what it is at (50, y+14), SOFT |
| facts | name SOFT, value LABEL, two to a line: power, noise, speed, size, what it holds |
| heading | 18 high: words at y+6, a groove at y+15 |
| a way | 22 high: makers on raised plates, 6 px, what goes in, arrow 14 wide, what comes out, the time at the right; under it a line each for a note and for the research (ALERT while it is missing) |
| list | groups with a heading each; entries 20 high, a slot and the name, as many columns of 130 as fit |

On the page a phone is narrower than any game window: a way then shows only the best of its makers, and facts stand one to a line.

## 10. Drone Tower: 176 x 206

| part | place |
| --- | --- |
| drones | 12 slots, six across, items at (8+18i, 20) and (8+18i, 38) |
| power, pads | block (126, 7, w 42); four lamps `sunken(126+11i, 40, 9, 9, WELL)`, FIRE_CORE while that pad charges |
| counts | item at (8, 60) and (62, 60), "3 / 8" (at rest / all) 20 px right of it; a groove at y 79 |
| lines | (8, 85) what is wrong or to do, ALERT; (8, 98) "They take 138 power now" LABEL; (8, 109) "Each item brought: about 214" SOFT |
| inventory | items (8, 124), hotbar (8, 182) |

## 11. Request tag: 176 x 174

| part | place |
| --- | --- |
| wishes | 18 slots, nine across, items at (8+18i, 20) and (8+18i, 38), amounts as counts; the chosen one on a copper plate |
| chosen | name (8, 63), amount box (118, 60, 50, 14), "Each costs about 96 power" (8, 78) SOFT, or "No supply chest has any" |
| inventory | items (8, 92), hotbar (8, 150) |

**By hand**, the first strip under "How to get it": "By hand" (8), plates 15 high from x 72 with "1", "5", "All: 12", DIM when there isn't enough; the time at the right. Under it
"Makes first" or, in ALERT, "Missing", and slots from x 72. With something in the queue the field ends 22 px higher: a groove, then a raised plate 20 x 20 for each line from x 8, its
progress 16 x 2 at the bottom in COPPER_LIGHT, and "Making 4 Cog" after them. In the world the same lines stand at the left edge, half way up, on 90000000.

## 12. Planner (`PlannerScreen`): the same panel

Plates at y 3: back (8), book (26), ledger (44), list (62), tree (80). Second line at y 23: the thing `sunken(8, 23, 18, 18)` and its name; at the right a minus, the number (44 wide), a plus,
"a minute". The field starts at y 44. List: research that is missing as plates with its icons, "To build" (slots with numbers, 20 apart), power and noise, "To bring", "Left over", then a line of 21 for
each kind of machine: plate with how many, arrow filled as far as they are busy, product, amount, power at the right. Tree: 9 px further in for each step down, with a fold plate 9 x 9. A click on
either opens the ways, machines and tuning plates for that one thing.

On the page a click on a thing plans that thing instead, and only "Plan its power too" can be switched; ways, tiers and plates are the best that is researched in the Overworld.

## 13. Teams (`TeamScreen`): 236 x 150..236

| part | place |
| --- | --- |
| head | title (8, 7); at the right the team's name with a square 8 x 8 of its colour before it, or "You work with everyone" SOFT |
| name | box (8, 20, 158, 16) and a button (170, 19, 58, 18): "Found" or "Rename"; a mere member sees a line in its place |
| colours | leader only: 16 squares 12 x 12, 13 apart, from (8, 41); WHITE frame round the one that is used |
| list | `sunken(6, y, 224, h, WELL)`, y 58 for the leader, 32 for a member, 42 without a team; rows of 13. Headings COPPER_LIGHT, a dot 6 x 6 (green here, DIM away, or a team's colour), names WHITE or PLATE, small raised plates at the right |
| said | at the foot of the list on black, COPPER_LIGHT, for eight seconds |
| foot | box for a player's name and "Invite" at H-58; "Leave the team", then "Really leave?" (8, H-25, 100) and "Back" (170, H-25, 58) |

## 14. Settings (`SettingsScreen`): W = clamp(width - 16, 220, 360), H = clamp(height - 16, 160, 300)

Plate with the arrow back (8, 3), title (30, 7), two tabs at the right: "World" and "Yours". World only: five presets as tabs at y 23, the one that fits what is set in COPPER. The field starts at
y 43 (Yours: 23). A row is 28 high or more: a groove, the name (10, y+5), its line under it from y+15, SOFT, and the control, 96 wide, at the right: a tab for a switch or a choice; for a number its
value at y+4, then minus, a gauge that can be dragged, and plus at y+14.

## 15. Works map with a plan (`MapScreen`, `MapBuild`, `LibraryScreen`): the whole window

| part | place |
| --- | --- |
| map | `sunken(6, 19, ...)`, 27 free at the right for the layers' plates (18 x 18, up to 19 apart; COPPER shown, DIM hidden), 25 at the foot |
| foot | "To me" 50, "-" and "+" 16, "Build" 42, and "Ledger" 50 at the right, all 16 high |
| build panel | 128 wide, 3 px in from the map's corner: four tools 18 x 18, 20 apart, and "Undo"; the plan on a plate 20 high; "Turn" and "Mirror"; "Height" with - and +; what to do with things in the way |
| forecast | lines of 10 under it: blocks and height, room, tower (2F6B3A, 8A5A10 for a part, ALERT for none), builders, power SOFT, "Not in stock:" with the items |
| plan | as it looks from above, one block a square, hanging on the pointer in a frame 8FC8FF; set down it pales, fills up as it is built, and has a bar 3 high under it; 9BE08A when done |
| library | 184 x 232: search and sorting, 36 slots, the plans you carry, name, size, and what to do with it |

The map on the page is a drawn stand-in and its numbers are worked out there: blocks and things from the plan, power from `core/drone/Cost`, reach 32 blocks round the tower.
