// Names as the game has them, and one plain line on what each thing does (the jobs in docs/SPEC.md sections 1 and 2).
/** The block a model belongs to: belts, dives, lodes and pipes come in several models. */
const blockOf = id => id.replace(/_belt_.*$/, '_belt').replace(/_dive_.*$/, '_dive').replace(/^(lode_[a-z]+)_\d$/, '$1').replace(/^pipe_.*$/, 'pipe');
const title = id => { const b = blockOf(id); return DATA.names?.[b]?.replace(/^Skarn (?=\w)/, '') ?? b.replace(/^skarn_/, '').split('_').map(s => s[0].toUpperCase() + s.slice(1)).join(' '); };
const PART = { left: 'left turn', right: 'right turn', up: 'going up', down: 'going down', in: 'way in', out: 'way out' };
/** The name in the model list, where every part of a belt is its own entry. */
const nameOf = id => { const p = PART[/_(?:belt|dive)_([a-z]+)$/.exec(id)?.[1]]; return title(id) + (p ? `, ${p}` : ''); };

const RATE = { stone: 10, iron: 20, diamond: 40 }, UNDER = { stone: 4, iron: 6, diamond: 8 };
const LINES = {
  burner_arm: 'Picks items up behind it and puts them down in front. Slow, and burns fuel.', swing_arm: 'Picks items up behind it and puts them down in front.', long_arm: 'Picks items up two blocks behind it and puts them down two blocks in front.', quick_arm: 'Moves items twice as fast as a swing arm. You can tell it which item to take.',
  line_post: 'Carries power on wires. Runs the machines within 3 blocks.', pylon: 'Carries power over long gaps, up to 20 blocks.', pipe: 'Carries water, steam or any other fluid, one at a time.', tank: 'Stores one fluid.',
  burner_drill: 'Digs ore out of the ground under it. Burns fuel.', bore: 'Digs ore out of a big patch of ground under it. Needs power.', stone_kiln: 'Smelts ore into ingots. Burns fuel.', arc_kiln: 'Smelts ore into ingots, two and a half times as fast as a stone kiln. Needs power.',
  stone_fabricator: 'Crafts one recipe over and over. Needs power.', iron_fabricator: 'Crafts one recipe over and over, twice as fast as the stone one.', diamond_fabricator: 'Crafts one recipe over and over, four times as fast as the stone one.',
  mixer: 'Stirs fluids and items into new materials, such as resin and sulfur.', still: 'Boils crude and splits it into tar and vapor.', intake_pump: 'Pumps water into pipes. Stands next to water.', seep_jack: 'Lifts crude out of a seep.',
  boiler: 'Burns fuel to turn water into steam.', steam_engine: 'Turns steam into power.', sunplate: 'Makes power from daylight.', flywheel: 'Stores spare power for later. Turns faster the fuller it is.', reckoner: 'Eats punch cards to research new machines.', great_bell: 'The end of the game: fill it with 60 castings, then ring it.',
  bulwark: 'A tough wall that holds the Skarn back.', felt_panel: 'Soaks up noise, so the Skarn sleep on.', bolt_turret: 'Shoots bolts at Skarn. Needs clips to fire.', lens_turret: 'Burns Skarn with a beam of light. Needs power, no ammo.', geode: 'Skarn sleep in here. Noise wakes them.',
  lode_iron: 'Iron ore in the ground. Put a drill on it.', lode_copper: 'Copper ore in the ground. Put a drill on it.', lode_coal: 'Coal in the ground. Put a drill on it.', lode_stone: 'Stone in the ground. Put a drill on it.', seep: 'Crude rises here and never runs dry. Put a seep jack on it.',
  skarn_chipper: 'Small and quick. Cuts at whatever is in its way.', skarn_ram: 'Heavy. Charges, and breaks what it hits.', skarn_lobber: 'Stays back and throws rocks.', skarn_monolith: 'Huge and slow. Breaks a wall in a few blows.', skarn_shot: 'The rock a lobber throws.',
};
function lineOf(id) {
  const m = /^(stone|iron|diamond)_(belt|dive|divider)(?:_([a-z]+))?$/.exec(id); if (!m) return LINES[blockOf(id)] ?? '';
  if (m[2] === 'divider') return 'Splits one belt into three, taking turns.';
  if (m[2] === 'dive') return m[3] === 'out' ? 'Brings the belt back up again.' : `Takes the belt underground, for up to ${UNDER[m[1]]} blocks.`;
  return `Carries ${RATE[m[1]]} items a second${{ up: ', up one block', down: ', down one block', left: ', round a corner', right: ', round a corner' }[m[3]] ?? ', in two lanes'}.`;
}

/** What hangs on the bones `item` (being worked on) and `sign` (being made) when a scene does not say. */
const HANG = { stone_kiln: ['raw_iron', 'iron_ingot'], arc_kiln: ['raw_copper', 'copper_ingot'], stone_fabricator: ['cog', 'cog'], iron_fabricator: ['relay', 'relay'], diamond_fabricator: ['logic_core', 'logic_core'], mixer: ['resin', 'resin'], still: ['tar', 'tar'], reckoner: ['brass_card', 'brass_card'],
  burner_drill: ['coal', 'coal'], bore: ['raw_iron', 'raw_iron'], bolt_turret: ['bolt_clip', 'bolt_clip'], great_bell: ['bell_cast', 'bell_cast'] };
