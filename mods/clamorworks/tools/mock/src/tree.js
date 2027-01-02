// ------------------------------------------------------------------------------------------------ what there is to unlock in the Nether: core/book/NetherBook.java, its columns as rungs of a ladder
const NETHER = DATA.techs.filter(t => t.y >= 24).sort((a, b) => a.x - b.x || a.y - b.y);
const RUNGS = [
  ['The way in', 'With cards from home.', t => t.x < 11],
  ['First weeks there', () => { const w = wayOf('echo_card', 'echo_press'), n = id => w.in.find(i => i[0] === id)[1]; return `Paid in Echo Cards. ${n('echo_crystal')} crystals from down here with ${n('logic_core')} logic cores and ${n('frame')} frame from home make ${w.out[0][1]} of them, so both worlds are needed.`; }, t => t.x > 10 && t.x < 13],
  ['Settled there', 'Nearly all of it is built with netherite, and the scrap for that comes out of ancient lodes.', t => t.x > 12 && t.x < 15 && !t.endless],
  ['After the Colossus', 'He has to fall once. Each Seam Heart he leaves goes into a Tuning Stand or a Skyship.', t => t.x > 14 && !t.endless],
];
/** What a research opens, where that isn't the thing in its picture, and which model or view shows it. */
const wayOf = (id, tech) => DATA.ways.find(w => w.tech === tech && w.out[0]?.[0] === id), amounts = l => l.map(([i, n]) => `${n} ${itemName(i).toLowerCase()}`).join(', ').replace(/, ([^,]*)$/, ' and $1');
const OPENS = {
  echo_press: { line: 'The card for everything below. Made in an Echo Chamber' }, through_the_fire: { name: 'Trains through portals', line: 'Lay the rail into a Nether portal and the train goes on at the other side, cargo, riders and all', view: 'Portal' },
  black_glass: { line: () => `Obsidian out of a mixer: ${amounts(wayOf('obsidian', 'black_glass').in)} and lava` }, bottled_blaze: { line: () => `Blaze rods without blazes: ${amounts(wayOf('blaze_rod', 'bottled_blaze').in)} and lava` },
  crystal_garden: { name: 'More crystals', line: () => { const a = wayOf('echo_crystal', 'singing_glass'), b = wayOf('echo_crystal', 'crystal_garden'); return `With lava in it, an Echo Chamber grows ${b.out[0][1]} crystals at a time instead of ${a.out[0][1]}`; } },
  old_bones: { line: () => { const [a, b] = wayOf('netherite_ingot', 'old_bones').in; return `An Echo Chamber makes a netherite ingot of ${a[1]} scrap and ${b[1]} gold. Minecraft's own recipe takes 4 of each`; } }, split_light: { name: 'Stronger beams', line: () => `Beam Turrets burn ${Math.round(TECHS.find(t => t.id === 'split_light').bonus.beam_damage * 100)}% hotter, and Cinder Skarn take double from them anyway` },
  something_larger: { name: 'Mother Seams on the map', line: 'The works map shows where the nearest one sleeps', show: 'mother_seam' }, the_colossus: { name: 'The Colossus', line: () => TECHS.find(t => t.id === 'the_colossus').deed + '. Long guns and Howlers help, and so do friends', show: 'colossus' },
  ours_now: { name: 'Stone Guards', line: 'A Tuning Stand wakes Skarn of your own: Rams and Monoliths that guard a place, follow you or walk a patrol', show: 'guard_monolith' }, one_note_two_worlds: { line: 'In the Great Bell, and it rings in both worlds' }, hot_air: { line: 'Flies anywhere in both worlds, with a crew of four, two of them at guns' },
};
const SHOWS = { lava_engine: 1, echo_chamber: 1, echo_relay: 'echo_relay_on', din_dynamo: 1, hush_post: 1, echo_gate: 1, netherite_belt: 'netherite_belt_straight', netherite_fabricator: 1, deep_drill: 1, netherite_clip: 1, howler: 1, skyship: 1, obsidian: 0 };
function netherTree(box, go) {
  const pic = (id, cls) => { const c = make('canvas', { width: 16, height: 16, className: cls }); c.setAttribute('aria-hidden', 'true'); const p = ITEM_PIC.get(id); if (p) c.getContext('2d').drawImage(p, 0, 0); return c; }, thing = t => t.icon.replace(/^minecraft:/, '');
  const cost = t => { const p = make('p', { className: 'cost' }); if (t.units) { p.append(`${t.name}: ${t.units} ×`); const all = Object.keys(t.cards); for (const c of all) { const i = pic(c, 'card'); i.title = itemName(c); p.append(i); } p.append(make('span', { className: 'sr', textContent: all.map(itemName).join(', ') })); } else p.append(t.name); return p; };
  RUNGS.forEach(([name, text, of], k) => {
    const list = make('ul'), rung = make('section', { className: 'rung' }, make('div', { className: 'step' }, make('b', { textContent: k || '' }), make('div', {}, make('h3', { textContent: name }), make('p', { textContent: typeof text === 'function' ? text() : text }))), list); if (!k) { rung.classList.add('first'); const c = make('canvas', { width: 16, height: 16 }); c.setAttribute('aria-hidden', 'true'); c.getContext('2d').putImageData(new ImageData(LAYERS[layer('mock_portal')].slice(), 16, 16), 0, 0); rung.querySelector('.step b').append(c); }
    for (const t of NETHER.filter(of)) { const o = OPENS[t.id] ?? {}, id = thing(t), line = typeof o.line === 'function' ? o.line() : o.line ?? DATA.look[id] ?? (DATA.tips[id] ?? '').split('. ')[0].replace(/\.$/, ''), to = o.view || (o.show ?? (SHOWS[id] === 1 ? id : SHOWS[id])), kids = [pic(id, 'pic'), make('div', {}, make('h4', { textContent: o.name ?? itemName(id) }), make('p', { textContent: line + '.' }), cost(t))], li = make('li'); if (to && (o.view || DATA.models[to])) { const b = make('button', { type: 'button', onclick: () => go(to, !!o.view) }, ...kids); li.append(b); } else li.append(make('div', { className: 'still' }, ...kids)); list.append(li); }
    box.append(rung);
  });
  const more = NETHER.filter(t => t.endless); box.append(make('p', { className: 'endless' }, make('b', { textContent: 'And without end: ' }), more.map(t => { const [k, v] = Object.entries(t.bonus)[0]; return `${t.name}, each time ${Math.round(v * 100)}% more ${say('bonus.' + k)}`; }).join('. ') + '.'));
}
