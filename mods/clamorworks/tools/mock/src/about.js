// Names as the game has them, and one plain line on what each thing does (the jobs in docs/SPEC.md sections 1 and 2).
/** The block a model belongs to: belts, dives, lodes and pipes come in several models. */
const blockOf = id => id.replace(/_belt_.*$/, '_belt').replace(/_dive_.*$/, '_dive').replace(/^(lode_[a-z]+)_\d$/, '$1').replace(/^pipe_.*$/, 'pipe');
const title = id => { const b = blockOf(id); return DATA.names?.[b]?.replace(/^Skarn (?=\w)/, '') ?? b.replace(/^skarn_/, '').split('_').map(s => s[0].toUpperCase() + s.slice(1)).join(' '); };
const PART = { left: 'left turn', right: 'right turn', up: 'going up', down: 'going down', in: 'way in', out: 'way out' };
/** The name in the model list, where every part of a belt is its own entry. */
const nameOf = id => { const p = PART[/_(?:belt|dive)_([a-z]+)$/.exec(id)?.[1]]; return title(id) + (p ? `, ${p}` : id === 'pipe_core' ? ', joint' : ''); };

const RATE = { stone: 10, iron: 20, diamond: 40 }, UNDER = { stone: 4, iron: 6, diamond: 8 };
/** The Skarn say nothing about themselves in the game, so these lines are the page's own. Blocks use the line the game shows when you look at them. */
const SKARN_LINES = { skarn_chipper: 'Small and quick. Cuts at whatever is in its way', skarn_ram: 'Heavy. Charges, and breaks what it hits', skarn_lobber: 'Stays back and throws rocks', skarn_monolith: 'Huge and slow. Breaks a wall in a few blows', skarn_shot: 'The rock a lobber throws' };
function lineOf(id) {
  const b = blockOf(id), t = DATA.look?.[b] ?? SKARN_LINES[id], m = /^(stone|iron|diamond)_(belt|dive)$/.exec(b); if (!t) return '';
  return `${t}.${m ? (m[2] === 'belt' ? ` ${RATE[m[1]]} items a second.` : ` Up to ${UNDER[m[1]]} blocks.`) : ''}`;
}

/** What hangs on the bones `item` (being worked on) and `sign` (being made) when a scene does not say. */
const HANG = { stone_kiln: ['raw_iron', 'iron_ingot'], arc_kiln: ['raw_copper', 'copper_ingot'], stone_fabricator: ['cog', 'cog'], iron_fabricator: ['relay', 'relay'], diamond_fabricator: ['logic_core', 'logic_core'], mixer: ['resin', 'resin'], still: ['tar', 'tar'], reckoner: ['brass_card', 'brass_card'],
  burner_drill: ['coal', 'coal'], bore: ['raw_iron', 'raw_iron'], bolt_turret: ['bolt_clip', 'bolt_clip'], great_bell: ['bell_cast', 'bell_cast'] };
