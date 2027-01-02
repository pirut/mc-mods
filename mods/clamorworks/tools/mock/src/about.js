// Names as the game has them, and one plain line on what each thing does: the words of lang/en_us.json.
/** The block a model belongs to: belts, dives, lodes, pipes, signals and nests come in several models. */
const blockOf = id => id.replace(/_far$/, '').replace(/_belt_.*$/, '_belt').replace(/_dive_(in|out)$/, '_dive').replace(/^(lode_[a-z]+)_\d$/, '$1').replace(/^heat_pipe_.*$/, 'heat_pipe').replace(/^pipe_(arm.*|core|straight)$/, 'pipe')
  .replace(/^(rail_signal|chain_signal)_.*$/, '$1').replace(/^(comparer|sensor)_on$/, '$1').replace(/^constant_board_off$/, 'constant_board').replace(/^echo_relay_.*$/, 'echo_relay').replace(/^(geode|spire_shard|spire|skarn_shot)(_.*)?_cinder$/, '$1_cinder').replace(/^geode_(small|tall)$/, 'geode').replace(/^tag_(.*)$/, '$1_tag').replace(/^crawler_track$/, 'crawler').replace(/^walker_leg$/, 'walker');
const OWN_NAME = { mock_furnace: 'Furnace', mock_chest: 'Chest', mock_wall: 'Deepslate Bricks', mock_wool: 'Wool', mock_rail: 'Rail', high_speed_rail: 'High-Speed Rail', spire: 'Spire', spire_shard: 'Spire Shard', mock_lava: 'Lava' };
const OWN_TITLE = { guard_ram: 'Stone Guard, Ram', guard_monolith: 'Stone Guard, Monolith', geode_cinder: 'Cinder Nest', skyship_gun: 'Skyship Gun', colossus: 'The Colossus' };
const title = id => { const b = blockOf(id); if (OWN_TITLE[b]) return OWN_TITLE[b]; if (b.endsWith('_cinder')) return 'Cinder ' + title(b.slice(0, -7)).replace(/^Lobbed /, ''); return DATA.names?.[b]?.replace(/^Skarn (?=\w)/, '') ?? OWN_NAME[b] ?? b.replace(/^skarn_/, '').split('_').map(s => s[0].toUpperCase() + s.slice(1)).join(' '); };
const PART = { left: 'left turn', right: 'right turn', up: 'going up', down: 'going down', in: 'way in', out: 'way out' };
/** The name in the model list, where every part of a belt is its own entry. */
const nameOf = id => { const p = PART[/_(?:belt|dive)_([a-z]+)$/.exec(id)?.[1]]; return title(id) + (p ? `, ${p}` : /^(heat_)?pipe_core/.test(id) ? ', joint' : /^geode_small/.test(id) ? ', small' : /^geode_tall/.test(id) ? ', tall' : ''); };

const RATE = Object.fromEntries(Object.entries(DATA.belts).map(([t, n]) => [t, n / 60])), UNDER = { stone: 4, iron: 6, diamond: 8, netherite: 10 };
/** The Skarn say nothing about themselves in the game, and Minecraft's blocks don't either, so these lines are the page's own. */
const OWN_LINES = { skarn_chipper_cinder: 'Small and quick, and it sets alight what it cuts. Fire does nothing to it, beams hurt it double', skarn_ram_cinder: 'Heavy. Charges through lava as if it were grass, and what it hits burns', skarn_lobber_cinder: 'Stays back and throws burning rocks', skarn_monolith_cinder: 'Huge, slow and red hot. Bolts and beams, never flames', skarn_shot_cinder: 'The burning rock a Cinder Lobber throws', spire_cinder: 'Grows at Cinder nests and throws burning shards far', spire_shard_cinder: 'What a Cinder Spire throws', geode_cinder: 'Cinder Skarn sleep inside. They hear your works from much farther off than at home',
  colossus: `Sleeps under a Mother Seam and stands up, ${model('colossus').size[1]} blocks tall, when it is hurt. Stomps, sweeps, rains basalt and roars your turrets silent. Everybody who took part gets a Seam Heart`, colossus_shard: 'One of the pipes from its back. It throws seven of them', guard_ram: 'Yours, out of the Tuning Stand. It charges at Skarn and hurts nobody else. Guards a place, follows you or walks a patrol', guard_monolith: 'Yours, out of the Tuning Stand. Slow, heavy and hard to move. Guards a place, follows you or walks a patrol', skyship_gun: 'One of two on a Skyship. Whoever sits at it aims it',
  skarn_chipper: 'Small and quick. Cuts at whatever is in its way', skarn_ram: 'Heavy. Charges, and breaks what it hits', skarn_lobber: 'Stays back and throws rocks', skarn_monolith: 'Huge and slow. Breaks a wall in a few blows', skarn_shot: 'The rock a lobber throws', spire: 'Grows at nests and throws shards far, at whoever comes near', spire_shard: 'What a spire throws',
  mock_rail: 'Minecraft\'s own rail. Trains do up to 18 blocks a second on it', high_speed_rail: 'Trains do up to 40 blocks a second on it', bulk_arm: 'Takes up to twelve of one thing at a swing', gun_car: 'A long gun on wheels. It fires while the train stands',
  mock_furnace: 'Minecraft\'s own furnace. Arms can load and empty it', mock_chest: 'A plain chest. Tags tell drones what it is for', mock_wall: 'Minecraft\'s own bricks make a good wall. Skarn have to cut through', mock_wool: 'Wool round loud machines soaks up their noise', mock_lava: 'The Nether has no water, but it has lakes of this. A pump and a Lava Engine turn it into power' };
function lineOf(id) {
  const b = blockOf(id), t = DATA.look?.[b] ?? DATA.tips?.[b]?.replace(/\.$/, '') ?? OWN_LINES[b], m = /^(stone|iron|diamond|netherite)_(belt|dive)$/.exec(b); if (!t) return '';
  return `${t}.${m ? (m[2] === 'belt' ? ` ${RATE[m[1]]} items a second.` : ` Up to ${UNDER[m[1]]} blocks.`) : ''}`;
}

/** What hangs on the bones `item` (being worked on) and `sign` (being made) when a scene does not say. */
const HANG = { arc_kiln: ['raw_copper', 'copper_ingot'], stone_fabricator: ['cog', 'cog'], iron_fabricator: ['relay', 'relay'], diamond_fabricator: ['logic_core', 'logic_core'], mixer: ['resin', 'resin'], still: ['tar', 'tar'], reckoner: ['brass_card', 'brass_card'],
  burner_drill: ['coal', 'coal'], bore: ['raw_iron', 'raw_iron'], bolt_turret: ['bolt_clip', 'bolt_clip'], great_bell: ['bell_cast', 'bell_cast'] };

// ---- the shelves of the model list
const GROUPS = ['Nether', 'Cinder Skarn', 'Belts', 'Arms', 'Machines', 'Heavy industry', 'Trains', 'Drones', 'Logic', 'Gear and vehicles', 'Defence', 'Skarn'];
function groupOf(id) {
  if (/_cinder$|^(colossus|mother_seam)/.test(id)) return 'Cinder Skarn'; if (/^(netherite_|echo_|din_dynamo|deep_drill|lava_engine|howler|hush_post|tuner|guard_|skyship|seam_heart|lode_(quartz|glow|ancient))/.test(id)) return 'Nether';
  if (/_belt_|_dive_(in|out)$|_divider$|^tin_hopper$/.test(id)) return 'Belts'; if (/_arm$/.test(id)) return 'Arms'; if (/^(skarn_|geode|spire)/.test(id)) return 'Skarn';
  if (/^(ember_reactor|heat_|turbine|tuning_mast|pump$|lode_ember)/.test(id)) return 'Heavy industry'; if (/^(engine|cargo_car|tank_car|gun_car|gun_wagon|high_speed_rail|station_post|rail_signal|chain_signal)/.test(id)) return 'Trains'; if (/^tag_|drone/.test(id)) return 'Drones';
  if (/^(comparer|sensor|constant_board|calculator|ledger_board)/.test(id)) return 'Logic'; if (/^(buggy|crawler|walker|repeater_rifle|scatter_gun|blast_launcher|flame_lance)/.test(id)) return 'Gear and vehicles';
  if (/turret|great_bell|long_gun|listening_post|_clip$|^ember_shell$/.test(id)) return 'Defence'; return 'Machines';
}
/** Models that only differ in a lamp, a distance or a shade, and parts that come with their machine, are not listed on their own. */
const VARIANT = /_far$|_item$|^lode_.*_[012]$|^(heat_)?pipe_arm|^heat_pipe_.*_[012]$|_signal_(red|amber)$|^(comparer|sensor)_on$|_board_off$|^walker_leg$|^crawler_track$|^echo_relay_(away|none)$|^skyship_gun$/;
const KEEP = /^heat_pipe_(core|straight)_0$/;
const LISTED = Object.keys(DATA.models).filter(id => !DATA.models[id].own && (!VARIANT.test(id) || KEEP.test(id)));
