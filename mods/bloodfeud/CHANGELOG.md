# Changelog

## Unreleased

- **Trade by caravan.** Packs trade at a price set by need and haggling, and every deal travels: mules with the goods
  in their chests and an escort of the buyer's grunts walk the cheapest way over the land and back. Rob a mule's
  chest, or kill the escort and keep the mules. The Ledger's map shows caravans on the road. See TRADE.md.
- **Crafts, leather and wool.** Packs raise a granary, a tannery and loom, a forge and watchtowers near their
  settlement, and their grunts come out in the pack's kit: dyed leather, chainmail and iron, iron weapons. Pens give
  leather and wool. Halls can be robbed and wrecked like worksites; worksites and halls now keep clear of the ground
  a settlement grows over. See CRAFTS.md.

## 0.1.0-beta.4

- **Pirut Lib is now a separate download.** It is no longer packed inside this mod. Launchers that install from Modrinth or CurseForge add it for you; if you install jars by hand, put [Pirut Lib](https://modrinth.com/mod/pirut-lib) in your mods folder too.
- **Sieges, if you turn them on** (`sieges=true`, off by default; asked for in #94 and #26). What a pack sends after
  you breaks through the blocks in its way when it can't reach you: wood, glass and stone for a camp's pack, deepslate for
  an Outpost's, iron for a Stronghold's, anything short of obsidian for a Town's. Blocks drop as if mined; chests and
  anything else that holds something are never broken; nothing happens with the `mobGriefing` game rule off. What
  a pack sent out no longer forgets a player it can't see: it is after the nearest one within 24 blocks. Stronger
  packs send bigger patrols, and from a Stronghold up a creeper comes along for the wall. With `sieges=false` nothing
  changes: Blood Feud still never touches a player's build.
- **Brutes rise from their own fights now** ([#73](https://github.com/pirut/mc-mods/issues/73)). A mob that lands
  three hits on you, takes a hit from you, and is still standing 10 seconds later walks off as a named Brute. A mob
  no longer rises because it watched you kill others of its kind: what happens to one mob never changes another.
  Killing you still makes a Brute on the spot. New Brutes say new things about the fight they lived through.
- New setting `hitsToRise` (default 3) replaces `killsToRise`.
- Fixed a Brute line that read "You thought I was just another brothers. I was." It now reads "You thought I was
  just one of my brothers. I was, until you let me live."
- **Packs that scheme** (the strategic layer, `strategy=true` by default). Packs near players weigh each night what to
  do by their own character instead of raiding by chance: raid, swear a pact (and maybe break it), kneel to a stronger
  pack of their kind, trade, or keep to themselves, and they hold to a plan for a few nights. They remember other packs
  and players (grudge, trust, fear) and size each other up with imperfect information.
- **Packs live off their ground**: food, water, stone, ore and rare ore, read from the biomes round their homes
  (caves included) off the server thread. Upkeep, tribute to Kings, and settlement upgrades that cost stone, ore and a
  food surplus. Rare ore makes a Boss stronger.
- **Splits**: a Brute bound to a player it hunts can walk out of an ambitious, bitter pack and found its own.
- **Packs hold real ground.** A pack's ground is no longer a circle: it is the chunks it has won, grown out from home
  across the land the way the land allows, along valleys and coasts, held back by mountains, rivers and the sea, drawn
  to what it lacks, pushed back by stronger neighbours. Raids take border ground; a weakened pack shrinks. Its borders
  are marked in the world with posts and banners in its colour (never by your builds), the Ledger's map shows each
  pack's ground, and walking into it tells you whose it is. What a pack's land gives is what it lives on. New setting
  `territory` (on; off keeps the old radius). A new pack, or one from an older world, settles into its first
  ground the day its land is read (up to 40 chunks), not a chunk a night. See TERRITORY.md.
- **Worksites, and wood.** Packs build farms, pens with real animals, fisheries and lumber camps on chunks of their own
  ground that suit them, with real blocks, and live off them: food, and wood, a new resource that settlements and
  worksites are built with. In sight, their grunts work them: farmers harvest and replant, herders mind the animals,
  fishers fish off the jetty, lumberjacks fell real trees on the pack's ground and plant saplings. Rob a worksite
  (crops, barrel, animals) or break it and the pack loses what it gives until it mends it, and remembers you. The
  Ledger's map marks each worksite. See WORKSITES.md.
- **Blood Feud speaks European Portuguese.** Each player sees it in their own game language (Portuguese for any
  Portuguese, English otherwise), without the mod on the client: Brutes' lines and epithets, news, pack chronicles,
  the Ledger (book and screen), `/bloodfeud` replies, relics, the map, stashes. Place names and pack titles follow
  Portuguese grammar ("o Clã da Ravina Musgosa"). New setting `language` (`auto`, `en_us`, `pt_pt`). English reads
  exactly as before. See TRANSLATING.md to add a language.
- **Miners you can watch, and rob.** What a pack's ground gives in stone and ore has to be carried home. While you can
  see a pack's settlement, two or three of its grunts walk out with pickaxes to real stone or ore nearby, dig at it
  (the cracks, swings and sounds only: they never take or change a block) and carry it home. Kill a miner on its way
  and it drops what it carried (cobblestone, raw iron, the odd diamond), and the pack has lost it. What nobody carries
  home reaches the pack's stores the next night anyway. `/bloodfeud mind` says what its miners dig and why.
- New setting `showTitles` (on by default). `showTitles=false` in `config/bloodfeud.properties` stops a Brute's name
  showing across the middle of the screen when it finds you or falls; the same words come as one chat line instead.
- Every choice goes in the pack's story with its reason; the Ledger (book and screen) shows each pack's mind.
- **Fix: a Brute that sank no longer splits in two.** A zombie Brute left under water turned into a drowned that kept
  its title, while the Brute itself came back as a zombie; skeletons did the same in powder snow (turning into strays),
  and so did pack grunts. The feud's Brutes and grunts now keep their form; wild mobs still turn as in vanilla.
- New commands `/bloodfeud mind` and `/bloodfeud strategy [on|off]`; new settings `strategy`, `strategyAsync` and
  `tuning.*`. With `strategy=false` the feud plays exactly as in beta.3 (tested night by night against it).
- Save format 3: worlds from earlier versions load as they were, and their packs get a character the first time it is
  needed.
- The ground round pack homes is read on one thread of its own, started with the world: on small machines the first
  reads no longer start a pool of threads on the server thread, and reading never takes more than one core.
- For developers: a test bridge (`tools/bridge`) that runs a headless dedicated server with the mod and drives it over
  RCON (`/bloodfeud bridge …` commands exist only with `-Dbloodfeud.bridge=true`), and Fabric game tests
  (`./gradlew :bloodfeud:fabric:runGametest`).

## 0.1.0-beta.3

- **Packs don't settle where you fought them.** A pack that forms withdraws 150 to 400 blocks first, to dry, level
  ground inside the world border that no other pack holds (read from the world generator or the Earth's map data,
  without loading anything), and makes its home and camp there. With no such ground, or in the Nether, it settles
  where it formed. Packs that already have a home keep it.
- **Packs patrol their ground.** Within about 500 blocks of its home, away from its camp, a pack's patrol can find you:
  a Brute and a few grunts, out of the dark and away from player blocks. A Brute of the pack that is hunting you
  always comes this way, Boss or not, anywhere in that ground. Every mob a pack sends out (a patrol, a garrison, a
  Packcaller's grunts) comes out the same way, drops nothing and gives no experience (after a reload too), and goes
  back to the pack when it's over: nothing it sent out stays behind. A pack whose Brutes are resting sends at most one
  wave of grunts until they're back.
- **A Brute that rises leaves.** It turns and walks off, toward its pack's home if it has one, and is gone once you
  can't see it (20 seconds at most). It never walks into ground that isn't loaded, and it can't hurt you while it
  goes. It rests about 5 minutes (saved, so a restart doesn't cut it short), then comes back through the feud:
  hunting you, on patrol, or at its pack's home.
- A mob rises at most once. A mob that saw kills while it wasn't loaded, or while too many Brutes were out, now rises
  later instead of never.
- The Ledger and `/bloodfeud packs` say "Camp (on the move to a new home)" while a pack picks its ground.
- New settings `retreatMinDistance`, `retreatMaxDistance`, `patrolRange`, `patrolChancePercent`, `risenLeaveSeconds`
  and `risenRestSeconds`.

## 0.1.0-beta.2

- **Camps get built whether or not you stay near.** Up to beta.1 a settlement was only built once every player was
  past a standoff distance (about 270 blocks at the default view distance), so a pack whose home you stayed around
  never got its camp or stronghold, though the Ledger said it had one.
- **You can watch them build.** While you can see the site, a crew of the pack's own mobs puts its new camp, upgrade or
  repair up block by block, a few blocks a second. While nobody can, it is built off screen, quickly, on ground loaded
  just for the build and let go after. It's one saved build either way: it carries on from the same step when you come
  into view, leave, or the server restarts.
- On the Earth, a site nobody can see has its cubes asked for, and with Earth Platform build 78 or later kept loaded,
  just for its build. Nothing is ever written to ground that isn't loaded, or to the Earth's void air.
- Killing a pack's builders stalls its build until the pack sends a new crew, about five minutes later. Its Brutes
  remember who killed their builders and say so.
- The Ledger, `/bloodfeud packs` and the maps say how far along a settlement is: "Camp, being built (40%)", or "Camp
  (not built yet)" before a pack has picked its site.
- Builders only place a block they can reach and see, and are only moved where it's safe to stand. A block no builder
  can get at is put up off screen later. Builders drop nothing, gear included, give no experience, and don't burn in
  daylight.
- A camp counts as its own only the blocks it put down, while they still stand: a player's block in the site is never
  replaced, even across a restart. A pack beaten down mid-build falls to ruin over everything it put up.
- A pack's site keeps room for a Stronghold, and no other pack builds there.
- New setting `campBlocksPerMinute`: each builder's pace (default 60). Stashes are filled as they are placed.

## 0.1.0-beta.1

- Blood Feud is now in beta. This release has the same code as 0.1.0-alpha.6; see its notes below.

## 0.1.0-alpha.6

- **Works in Earth Platform worlds.** Packs find ground and build their camps, outposts, strongholds and towns at
  real heights, from below sea level to the high mountains, with or without Sable. Earth Platform stays optional.
- Fixed Earth servers freezing, and being stopped by the watchdog, while a pack far from any player looked for a camp
  site: it waited for map downloads on the server thread.
- On the Earth, player builds and containers are protected at every height and while no one is near to keep them
  loaded. A settlement only counts as built once its blocks are really in the world.
- Settlements that older versions recorded on the Earth are let go, because some were never built: those packs find
  a new site, and whatever stands at the old one is left alone.
- On the Earth, bells scare Brutes, the spawn safe radius follows where new players arrive, and new packs are named
  after the biome they stand in.
- If Blood Feud can't work with the installed Earth Platform, it says so once in the log and builds nothing there.
- Fixed camps writing over player blocks that stand in the camp's own places, in every dimension: bricks where a
  campfire was are no longer turned back into a campfire by a ruin, repair or upgrade, and the rest of the camp still
  ruins and repairs around them.
- Fixed camp stash chests always being empty: their loot was wiped as they were named. A repair still never refills a
  stash that was emptied.

## 0.1.0-alpha.5

- Automatic settlement changes (new camps, tier upgrades, ruinations, repairs, abandoned-site crumbling, and faction banner swaps) now only happen off-screen while players are outside view/standoff range, preventing structures from popping in front of players.
- In-flight automatic settlement builds immediately pause if a player approaches and seamlessly finish once the player leaves.
- Off-screen settlement updates use brief, auto-expiring, concurrency-capped chunk tickets that are released immediately upon completion, pause, cancellation, or shutdown.
- Manual operator commands (`/bloodfeud camp ...`, `upgrade`, `ruin`) continue to apply immediately on demand.

## 0.1.0-alpha.4

- **Growing gang camps and towns.** Packs now build physical settlements at their home and expand them as they grow: **Camp -> Outpost -> Stronghold -> Town** (crowning a King unlocks a Town). Each of the six mob families builds in its own vanilla block palette, with tents, watchtowers, boss halls, fortified walls, gatehouses, tavern, jail, war forge, smuggler stalls, loot stashes, and garrison patrols. Settlements build incrementally only in loaded chunks and protect player builds and containers.
- **Ruined settlements and recovery.** All four tiers have ruined forms (**Ruined Camp / Outpost / Stronghold / Town**) when a pack's numbers are beaten down or when a pack is wiped out, and packs automatically repair their home if they rebuild.
- **Toggleable.** Set `buildCamps=false` in `config/bloodfeud.properties` or run `/bloodfeud camps off` in-game to return to classic Blood Feud without physical settlements.
- **Operator camp commands.** Spawn, upgrade, or ruin camps on demand with `/bloodfeud camp <family> [camp|outpost|stronghold|town] [ruined]`, `/bloodfeud camp upgrade`, `/bloodfeud camp ruin`, and `/bloodfeud camps [on|off]`.
- Needs Pirut Lib 0.1.0-alpha.3.

## 0.1.0-alpha.3

- **Scars you can see on the body.** With Blood Feud on your client, a Brute that came back from death wears its
  scars: a charred face and chest (burned), a stitched gash (cut), arrow holes (pierced), claw marks (mauled), soot
  (blasted), algae (drowned) and bandages (broken). Painted for zombies, husks, drowned, skeletons, strays, wither
  skeletons, piglins, illagers, witches and spiders, mirrored on some Brutes so the same scar doesn't look the same
  on everyone. Players without the mod still see the particles.
- Needs Pirut Lib 0.1.0-alpha.3.

## 0.1.0-alpha.2

- **Ledger and Map screens.** With Blood Feud on your client, press J (or use the ledger) to open a full Ledger:
  Overview, Packs, Brutes and a Map tab. Pack pages show the banner, Boss and Brutes, grunts, rivals, your grudge
  and the pack's story so far. Brute pages show a 3D portrait wearing what it wears, traits you've found out (hover
  to read them), scars, what it carries and what it remembers about you. The map draws the land around you with
  every pack home you know, lines from Kings to their vassals, and a red X on each Brute hunting you; drag to pan,
  scroll to zoom, click to open a page. Players without the mod still get the book and the map item.
- **The Feud Ledger book**, given the first time a Brute finds you (or with `/bloodfeud book`), rewrites itself every
  time you open it. **Map of the Feuds** item (`/bloodfeud mapitem`) marks each pack home with a banner in its color.
- **They take your gear.** The Brute that kills you takes your best weapon and the armor you wore (never your
  helmet), wears it, and fights you with it. Kill it to get everything back. If it dies away from you, its pack's Boss
  takes the loot. Mobs that can't show gear (spiders, witches) take only the weapon. Only real weapons are taken
  (swords, axes, tridents, maces, and bows for skeletons). `takeGear` setting to turn it off.
- **Scars do something now**, and you can see them: Burned Brutes smoke and can set you on fire; Blasted ones shed
  ash, take half damage from explosions and hold their ground; Drowned ones drip water and can't drown; Cut ones
  bleed and hit 10% harder; Mauled ones bleed and shrug off wolves; Pierced ones take 25% less from arrows; Broken
  ones walk slower but are hard to knock back.
- **No two Brutes alike.** No two living Brutes share an epithet (new scar epithets, and made-up ones when the list
  runs dry). Each has its own size, and Bosses and Kings are bigger. Each wears its own armor trim pattern, in a
  material that matches its pack's color.
- Balance: a little less health and damage per level (a level 20 King has about 6.5 times a normal mob's health,
  was 7.5), spider and witch hides capped lower.
- Packs keep a short history (formed, risen, raided, challenged, crowned), saved with the world.
- `/bloodfeud scar <scar> <name>` for operators. `giveLedger` setting to turn the free ledger off.
- Needs Pirut Lib 0.1.0-alpha.2.

## 0.1.0-alpha.1

First alpha.

- Mobs that see you kill three of their kind and live, or that kill you, rise as named Brutes with a level, an
  epithet, traits you have to find out, and a memory of you.
- Brutes band together into packs of their own family (Rotten, Bones, Illagers, Nether), with a home named after
  where they formed, a color (dyed caps, and a banner on the Boss) and a Boss.
- Packs grow every night, raise new Brutes, change Bosses through challenges, raid rival packs, and swallow packs of
  their own kind to crown a King. Kill a King and its packs split.
- Brutes meet you with a title card, a boss bar and a line that remembers what happened between you. Traits change
  fights: immunities, instant-kill weaknesses, venom, theft, blinking, fears of fire, wolves, cats and bells.
- Killed Brutes can come back scarred unless the kill was final (a critical hit with a sword or axe, or lava).
- Far-away packs sleep and catch up later; grudges follow you across the world; at most 64 packs per world.
- Six families: Rotten, Bones, Illagers, Nether, Spiders (Nests) and Witches (Covens).
- Relics: Bosses, Kings and Brutes of level 10+ drop a named weapon stronger than any enchanting table makes,
  shaped by its owner's traits (poison, slowness, Looting, Fire Aspect, speed, health).
- Over 400 lines and 160 epithets that bring up your shared history (the place, the days, the stolen item, the
  scar, the King), with no repeats until a Brute runs out, plus a word or two mid-fight. Names built from syllables.
- A short cooldown between rises, and nothing rises on Peaceful.
- `/bloodfeud`, `/bloodfeud brute <name>` and `/bloodfeud nemesis`, plus operator commands. Server only: players
  don't need the mod.
