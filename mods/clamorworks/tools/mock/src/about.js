// Names as the game has them, and one plain line on what each thing does: the words of lang/en_us.json.
/** The block a model belongs to: belts, dives, lodes, pipes, signals and nests come in several models. */
const blockOf = id => id.replace(/_far$/, '').replace(/_belt_.*$/, '_belt').replace(/_dive_(in|out)$/, '_dive').replace(/^(lode_[a-z]+)_\d$/, '$1').replace(/^heat_pipe_.*$/, 'heat_pipe').replace(/^pipe_(arm.*|core|straight)$/, 'pipe')
  .replace(/^(rail_signal|chain_signal)_.*$/, '$1').replace(/^(comparer|sensor)_on$/, '$1').replace(/^constant_board_off$/, 'constant_board').replace(/^geode_.*$/, 'geode').replace(/^tag_(.*)$/, '$1_tag').replace(/^crawler_track$/, 'crawler').replace(/^walker_leg$/, 'walker');
const OWN_NAME = { mock_furnace: 'Furnace', mock_chest: 'Chest', mock_wall: 'Deepslate Bricks', mock_wool: 'Wool' };
const title = id => { const b = blockOf(id); return OWN_NAME[b] ?? DATA.names?.[b]?.replace(/^Skarn (?=\w)/, '') ?? b.replace(/^skarn_/, '').split('_').map(s => s[0].toUpperCase() + s.slice(1)).join(' '); };
const PART = { left: 'left turn', right: 'right turn', up: 'going up', down: 'going down', in: 'way in', out: 'way out' };
/** The name in the model list, where every part of a belt is its own entry. */
const nameOf = id => { const p = PART[/_(?:belt|dive)_([a-z]+)$/.exec(id)?.[1]]; return title(id) + (p ? `, ${p}` : /^(heat_)?pipe_core/.test(id) ? ', joint' : id === 'geode_small' ? ', small' : id === 'geode_tall' ? ', tall' : ''); };

const RATE = { stone: 10, iron: 20, diamond: 40 }, UNDER = { stone: 4, iron: 6, diamond: 8 };
/** The Skarn say nothing about themselves in the game, and Minecraft's blocks don't either, so these lines are the page's own. */
const OWN_LINES = { skarn_chipper: 'Small and quick. Cuts at whatever is in its way', skarn_ram: 'Heavy. Charges, and breaks what it hits', skarn_lobber: 'Stays back and throws rocks', skarn_monolith: 'Huge and slow. Breaks a wall in a few blows', skarn_shot: 'The rock a lobber throws',
  mock_furnace: 'Minecraft\'s own furnace. Arms can load and empty it', mock_chest: 'A plain chest. Tags tell drones what it is for', mock_wall: 'Minecraft\'s own bricks make a good wall. Skarn have to cut through', mock_wool: 'Wool round loud machines soaks up their noise' };
function lineOf(id) {
  const b = blockOf(id), t = DATA.look?.[b] ?? OWN_LINES[b], m = /^(stone|iron|diamond)_(belt|dive)$/.exec(b); if (!t) return '';
  return `${t}.${m ? (m[2] === 'belt' ? ` ${RATE[m[1]]} items a second.` : ` Up to ${UNDER[m[1]]} blocks.`) : ''}`;
}

/** What hangs on the bones `item` (being worked on) and `sign` (being made) when a scene does not say. */
const HANG = { arc_kiln: ['raw_copper', 'copper_ingot'], stone_fabricator: ['cog', 'cog'], iron_fabricator: ['relay', 'relay'], diamond_fabricator: ['logic_core', 'logic_core'], mixer: ['resin', 'resin'], still: ['tar', 'tar'], reckoner: ['brass_card', 'brass_card'],
  burner_drill: ['coal', 'coal'], bore: ['raw_iron', 'raw_iron'], bolt_turret: ['bolt_clip', 'bolt_clip'], great_bell: ['bell_cast', 'bell_cast'] };

// ---- the shelves of the model list
const GROUPS = ['Belts', 'Arms', 'Machines', 'Heavy industry', 'Trains', 'Drones', 'Logic', 'Gear and vehicles', 'Defence', 'Skarn'];
function groupOf(id) {
  if (/_belt_|_dive_(in|out)$|_divider$|^tin_hopper$/.test(id)) return 'Belts'; if (/_arm$/.test(id)) return 'Arms'; if (/^(skarn_|geode)/.test(id)) return 'Skarn';
  if (/^(ember_reactor|heat_|turbine|tuning_mast|pump$|lode_ember)/.test(id)) return 'Heavy industry'; if (/^(engine|cargo_car|tank_car|station_post|rail_signal|chain_signal)/.test(id)) return 'Trains'; if (/^tag_|drone/.test(id)) return 'Drones';
  if (/^(comparer|sensor|constant_board|calculator|ledger_board)/.test(id)) return 'Logic'; if (/^(buggy|crawler|walker|repeater_rifle|scatter_gun|blast_launcher|flame_lance)/.test(id)) return 'Gear and vehicles';
  if (/turret|great_bell|long_gun|listening_post/.test(id)) return 'Defence'; return 'Machines';
}
/** Models that only differ in a lamp, a distance or a shade, and parts that come with their machine, are not listed on their own. */
const VARIANT = /_far$|_item$|^lode_.*_[012]$|^(heat_)?pipe_arm|^heat_pipe_.*_[012]$|_signal_(red|amber)$|^(comparer|sensor)_on$|_board_off$|^walker_leg$|^crawler_track$/;
const KEEP = /^heat_pipe_(core|straight)_0$/;
const LISTED = Object.keys(DATA.models).filter(id => !DATA.models[id].own && (!VARIANT.test(id) || KEEP.test(id)));
