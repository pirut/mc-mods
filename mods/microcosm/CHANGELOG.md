# Changelog

## 0.1.0-alpha.1

- Being small looks small. A small eye sees as the cameras of films about tiny people do: sharp close up with the
  giant world behind it soft, as through a macro lens (look at something far and it comes into focus); a wider view,
  so that what is near towers and runs out of the top of the picture; air between you and big things, which pale and
  loom; motes of dust drifting by. It all comes on as you shrink. Each has its own switch (`macro_focus`, `wide_lens`,
  `looming_haze`, `dust_motes`), and `lens_edges` (bent, darkened picture edges) is there for who wants it, off to
  start with. Blocks within building distance stay sharp.
- First version: the Shrink Ray shrinks you to 1/128 of your size right where you stand, and grows you back on the
  same spot. You never leave: no loading screen, no other dimension, no other place.
- Every block's top is a small world, 128 small blocks to a block, there in the normal world itself. About thirty
  kinds of block are each their own biome (meadow, taiga, mushroom fields, glacier, canyons, crimson and warped
  forests, a soul sand valley, End highlands and more) with their own trees and plants.
- While you shrink, the small ground, flowers and trees rise out of the blocks round you, and you end up standing on
  them. The mobs, plants, dropped items and blocks of the normal world are simply still there, now huge.
- Every block in the game is something when you are small, not only whole cubes. A slab is a plateau half a block
  up, stairs are two terraces, and a carpet, a chest, a bed or a closed trapdoor has ground on its top, made of what
  it is made of. Thin things (fences, walls, panes, doors, chains, torches) stand as giant posts with the land going
  on round their feet, and the block under a fence or under a slab in the upper half keeps its ground. Powder snow is
  a block of snow. Blocks nothing is known of, from other mods too, get ground of their own shape in their own colour.
- Small players walk, jump, fall, step and reach in proportion, and full-size mobs do not shove them.
- The side of a full block next to the small world is a rough cliff of small blocks of the block's own kind (a grass
  lip over dirt, sand over sandstone, stone with its veins), with dents, bulges and ledges, not a flat giant wall. It
  is real ground: climb it, dig it, build on it.
- There are things to find. About one block top in six has something on it that somebody small once built or somebody
  big once lost: a ring of standing stones, the broken walls of a ruined hall, a camp of tents round a fire that is
  still lit, a village of houses round a well, a round tower with a stair winding up inside it to a light at the top,
  and now and then a giant's sword stuck point down in the ground. Each hides a small block of ore to dig out. They
  are built of what suits the ground: sandstone in deserts, nether brick in the Nether, purpur in the End.
- By night a village, camp, ruin or tower is lit by its lamps and fires: a warm glow in the dark, seen from blocks away.
  The land round a village or camp eases up or down to its level ground instead of ending in a wall.
- Small villagers live in the small villages, each with a trade, ambling about between the houses. Small sheep, cows,
  pigs and chickens graze the small meadows by day; small zombies and spiders come out on them in the dark.
- The small world keeps every small block within three quarters of a block of where you stand, measured from you and
  not from your block, so the ground you walk onto across a block's edge is already sharp.
- Rain is something else when you are small: each drop is as big as your head, is seen coming down, bursts where it
  lands and thumps you if it lands on you. The game's own block-wide sheets of rain are not drawn for a small eye.
- Water is a sea. A block of water is 128 small blocks of small water deep, over a bed of sand, gravel and clay with
  seagrass and kelp. Where land meets it the ground runs down to a sand beach that goes on under the water line and
  falls away to the deep, so you walk down the shore and wade in. Lava has shores of basalt and blackstone. Dig the
  bed and the water fills the hole; build in it as anywhere.
- The plants of the normal world are part of the small one. A tuft of grass is a stand of blades as tall as towers, a
  poppy is a stalk as thick as a tree with a red head the size of a house, a mushroom is a roof to shelter under, a
  sunflower is two blocks of trunk with a wheel of petals facing east, sugar cane is a grove of canes, a lily pad a
  raft. They are grown of small blocks where the plant stands, so you climb them, dig them and build on them, and
  the game's own flat picture of the plant, 128 times the size, is no longer drawn through them.
- Animals and monsters of the small world. Round a small player, sheep, cows, pigs and chickens the size of the
  player graze on the small meadows by day, and zombies and spiders come out in the dark and hunt. They are the
  game's own mobs made small: hit them, be hit, shear the sheep, take what they drop.
- The small world is lived in: shoals of cod, salmon and tropical fish swim in the small seas and scatter when you swim
  at them, and bees drift over the small meadows by day. They are scenery, made by each player's own game.
- Giants are felt. Every step a full-size mob or player takes near a small player lands as a thud in the ground that
  shakes the view, harder the heavier the giant and the nearer the foot.
- The small world takes the light of the place it is in: dark in a cave, warm by torchlight, not lit as if under the
  open sky wherever it is.
- Smoother walking: the small world is no longer rebuilt on the game's main thread each time you cross on to the next
  block, and only the part of it in view is drawn.
- Digging and building while small: the small block you look at is outlined, holding attack breaks it, and using a
  block puts one against it. It is kept, saved, solid, and seen by everyone near. Survival rules hold: breaking takes
  the time the block and your tool make it take, tools wear, drops go to your inventory, placed blocks are used up.
- The small plants on the small ground (grass, ferns, flowers, dead bushes, moss carpets) are blocks like any other:
  you aim at them by their own outline, break them, build over grass, and they break when the ground under them is
  dug away. Before, they were only drawn: they could not be aimed at or broken, and hung in the air over a hole.
- The outline of small grass and flowers is where the plant is drawn (it was set a quarter of a block off), and so
  are the cracks on a flower being broken. A broken plant throws flat scraps of its own texture, as the game's
  own bits are, in place of tiny whole plants tumbling.
- Block updates in the small world: plants, floor torches, carpets and snow with nothing under them break (drops go
  to you), and sand and gravel with nothing under them fall.
- A small player's clouds no longer flicker: they are drawn with the sky, out of reach of the tiny near distance.
- A dedicated server makes its new world Cubic by itself (a `level-type` left at the default is taken as Cubic).
- A small player's third-person camera stops at small-world blocks instead of sinking into the ground.
- Running while small no longer throws giant sprint dust (bits of the full-size block underfoot, each many small
  blocks wide) across the screen.
- A small player's footsteps and view bob go by their own small steps, as a full-size player's do (they were
  silent and still). Digging and building make the game's own hit, break and place sounds at once.
- The size change is eased between server ticks on screen, so shrinking and growing are one smooth motion.
- Shrinking, you ride up on the small ground as it rises out of the block, instead of it closing over you.
- A small player's legs swing at the pace of their own small steps (they slid along with legs nearly still).
- Hitting and breaking a small block throws off small block bits that land on the small ground.
- A small player no longer gets kicked from a server for "flying" while standing on small-world ground.
- A small player who ends up where there is no small world (the Nether, say) grows back.
- Close to a small player the small world is real cubes of real blocks, lit and meshed by the Chunks3 cube mesher
  (needs Chunks3 0.1.0-beta.10) and drawn 128 times smaller: true light and shade, and every dug and placed block.
  Block spaces further off are cubes of coarser blocks (2, 4 and 8 small blocks to one), five blocks out.
- Seen from full size: each block's small trees stand on it, tiny, and what small players built is a tiny model.
- New worlds are Cubic while the mod is installed.
- The third-person camera stops at the small world's ground and trees while you shrink too, not only once small.
- Bits of small blocks being dug are little cubes of the block that fly, tumble and settle on the small ground (the game's own particles did not show at that size).
- A small player no longer shoves a full-size player or mob standing on the same spot.
- Name tags of small players shrink with them, just over their heads, instead of a full-size tag that gives them away.
- A small player's motion is worked out in their own size and made small only where they move, so everything moves in
  proportion: walking, jumping, falling, creative flight (which shot a small player far up), swimming, climbing,
  knockback, elytra and rockets.
- Grass, flowers, bushes and other plants in the small world can be aimed at and broken, like any small block.
- A block of water or lava that is a small sea round you no longer also shows the game's own flat sheet of it lying
  through the small waves.
- Two more things to find on the small ground: a stepped pyramid with a way in and a lit chamber, and a castle with
  a wall walk, four corner towers, a gate and a keep.
- Every extra has its own switch in `config/microcosm.properties`: each kind of thing built on the small ground,
  grown plants, small animals, monsters and villagers, small rain, fish, bees, giants' steps, the glow by night and
  more. `vanilla_friendly=true` turns them all off at once. A server's switches for the small world itself reach its
  players' games, so both make the same world.
